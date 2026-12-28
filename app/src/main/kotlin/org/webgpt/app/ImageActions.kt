package org.webgpt.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.security.SecureRandom
import java.util.Locale
import org.json.JSONObject

/**
 * Share/save dialog for images in the WebView.
 *
 * On keypad phones it opens from the D-pad highlight (Center on a picture,
 * or LEFT softkey → Image actions); long-press still works where touch
 * exists. It offers two actions: share the image
 * through the system chooser, or save it into the public Download folder. http(s)
 * images are fetched natively with the WebView's cookies, because the URL usually
 * needs the logged-in session. data: images are decoded in place, and blob: images
 * are read by the page and handed over through the bridge.
 *
 * Long-press and dialog callbacks run on the UI thread. Network and disk work
 * runs through the downloads save-work gate (two jobs at a time, the rest
 * queued), and toasts and the chooser are posted back to the UI thread.
 */
internal class ImageActions(private val activity: MainActivity) {

    private val folder = DownloadFolder(activity)

    /**
     * Blob image shares waiting for the page to hand their bytes
     * back, each under its own id (see [PendingBlobs]). The read
     * used to go through the bridge's generic shareFile with no
     * failure path at all: a blob the page could no longer read
     * (revoked, or living in a popup while the read ran in the
     * main page, where that blob does not exist) simply never
     * answered, and "Loading image to share..." was the last the
     * user heard of it.
     */
    private val pendingShares = PendingBlobs<Unit>()
    private val shareIds = SecureRandom()

    fun attachTo(webView: WebView) {
        webView.setOnLongClickListener {
            val result = webView.hitTestResult
            val imageUrl = result.extra
            if (result.type == WebView.HitTestResult.IMAGE_TYPE && !imageUrl.isNullOrEmpty()) {
                showDialog(imageUrl, webView)
                true
            } else {
                false
            }
        }
    }

    /**
     * Also opened from the D-pad menu (no long-press on a keypad
     * phone). [source] is the view the image was found in — the
     * main page or a popup: a blob: image only exists in that
     * view's page, so its read must run there, not in whichever
     * view happens to be main.
     */
    internal fun showDialog(imageUrl: String, source: WebView?) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_image_actions, null)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.image_actions_title)
            .setView(view)
            .create()

        view.findViewById<View>(R.id.action_share)?.setOnClickListener {
            dialog.dismiss()
            toast("Loading image to share...")
            shareImage(imageUrl, source)
        }
        view.findViewById<View>(R.id.action_download)?.setOnClickListener {
            dialog.dismiss()
            toast("Downloading image...")
            downloadImage(imageUrl, source)
        }
        view.findViewById<View>(R.id.action_cancel)?.setOnClickListener {
            dialog.dismiss()
        }
        // RIGHT softkey = Back, as in every dialog (see Ui.kt).
        dialog.rightSoftkeyIsBack()
        dialog.show()
        // Keypad: land focus on the first action so Center works at once.
        // Posted: requesting before the window settles can lose the focus.
        view.findViewById<View>(R.id.action_share)?.post {
            view.findViewById<View>(R.id.action_share)?.requestFocus()
        }
    }

    // ---- share ----------------------------------------------------------------------------

    /** Fetches [url] into the cache directory, then opens the share chooser. */
    private fun shareImage(url: String, source: WebView?) {
        val trimmed = url.trim()
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            shareDataUrl(trimmed)
            return
        }
        if (trimmed.startsWith("blob:", ignoreCase = true)) {
            shareBlobImage(trimmed, source)
            return
        }
        fetchImage("image-share", url, source) { connection, mime ->
            val extension = FileNames.extensionForMime(mime) ?: DEFAULT_EXTENSION
            val file = File(activity.cacheDir, "shared_image_${System.currentTimeMillis()}.$extension")
            try {
                // Bounded like every other copy (ShareCopy): the
                // server chooses how much it sends, and a share
                // cache file must not take the phone's last bytes.
                val limit = ShareCopy.limitFor(activity.cacheDir.usableSpace)
                val declared = connection.contentLengthLong
                if (!ShareCopy.fits(declared, limit)) {
                    throw java.io.IOException(activity.getString(R.string.image_no_room))
                }
                val total = connection.inputStream.use { input ->
                    FileOutputStream(file).use { ShareCopy.copy(input, it, limit) }
                }
                if (total < 0) {
                    throw java.io.IOException(activity.getString(R.string.image_no_room))
                }
                // Empty or short of the declared length: sharing a
                // zero-byte/truncated image helps nobody; the catch
                // below deletes the cache file (ShareCopy.complete).
                if (!ShareCopy.complete(declared, total, connection.contentEncoding)) {
                    throw java.io.IOException(activity.getString(R.string.image_incomplete))
                }
            } catch (e: Exception) {
                file.delete()
                throw e
            }
            activity.runOnUiThread { shareFile(file, mime) }
        }
    }

    /** Decodes an inline data: image into the cache directory, then opens the share chooser. */
    private fun shareDataUrl(dataUrl: String) {
        activity.downloads.runSaveWork("image-share-data") {
            try {
                // Same rules as every other page-handed file
                // (ShareFileData): only ;base64 decodes, empty is
                // refused, and the payload is size-checked from its
                // base64 length before decoding — against the share
                // cap and against the cache volume's free space, so
                // an inline image cannot fill the phone either.
                when (ShareFileData.reject(dataUrl)) {
                    ShareFileData.Reject.TOO_LARGE -> {
                        toast(activity.getString(R.string.share_file_too_large), long = true)
                        return@runSaveWork
                    }
                    ShareFileData.Reject.NOT_A_DATA_URL,
                    ShareFileData.Reject.NOT_BASE64,
                    ShareFileData.Reject.EMPTY -> {
                        toast(activity.getString(R.string.share_file_unreadable), long = true)
                        return@runSaveWork
                    }
                    null -> Unit
                }
                val comma = dataUrl.indexOf(',')
                val payload = dataUrl.substring(comma + 1)
                val limit = ShareCopy.limitFor(activity.cacheDir.usableSpace)
                if (ShareFileData.decodedSize(payload) > limit) {
                    toast(activity.getString(R.string.image_no_room), long = true)
                    return@runSaveWork
                }
                val mime = FileNames.mimeOfDataUrl(dataUrl).takeIf { it.startsWith("image/") } ?: DEFAULT_MIME
                val extension = FileNames.extensionForMime(mime) ?: DEFAULT_EXTENSION
                val bytes = Base64.decode(payload, Base64.DEFAULT)
                if (bytes.isEmpty()) {
                    toast(activity.getString(R.string.share_file_unreadable), long = true)
                    return@runSaveWork
                }
                if (bytes.size.toLong() > limit) {
                    toast(activity.getString(R.string.image_no_room), long = true)
                    return@runSaveWork
                }
                val file = File(activity.cacheDir, "shared_image_${System.currentTimeMillis()}.$extension")
                try {
                    FileOutputStream(file).use { it.write(bytes) }
                } catch (e: Exception) {
                    file.delete()
                    throw e
                }
                activity.runOnUiThread { shareFile(file, mime) }
            } catch (e: Exception) {
                Log.e(TAG, "inline image share failed", e)
                toast("Failed: ${e.message}", long = true)
            }
        }
    }

    /**
     * A blob: URL only exists inside the page it came from, so
     * that page reads it and hands the bytes back as a data URL
     * under this share's id; [handleBlobShareResult] then runs
     * the same bounded decode-and-chooser path as an inline
     * image. Conversation images in ChatGPT are blob: URLs. A
     * read the page cannot finish answers through
     * [handleBlobShareFailed], and a page that never answers at
     * all (navigated away, popup closed, renderer killed) times
     * out — either way the user hears it failed instead of
     * waiting on a share that is not coming.
     */
    private fun shareBlobImage(blobUrl: String, source: WebView?) {
        val webView = source ?: activity.webViewOrNull
        if (webView == null) {
            toast("Failed: page not ready", long = true)
            return
        }
        // The id is random, not a counter: the bridge is reachable
        // from page script, and a guessable id would let the page
        // answer a share it was never asked to read.
        var id = shareIds.nextInt()
        while (id == 0 || !pendingShares.add(id, Unit)) {
            if (pendingShares.isFull) {
                toast(activity.getString(R.string.image_share_waiting_full), long = true)
                return
            }
            id = shareIds.nextInt()
        }
        webView.evaluateJavascript(blobShareScript(blobUrl, id), null)
        webView.postDelayed({
            if (pendingShares.take(id) != null) {
                toast(activity.getString(R.string.image_share_failed), long = true)
            }
        }, BLOB_SHARE_TIMEOUT_MS)
    }

    /** The page delivered the bytes of the image share asked for in [shareBlobImage]. */
    internal fun handleBlobShareResult(dataUrl: String, id: Int) {
        if (pendingShares.take(id) == null) return
        shareDataUrl(dataUrl)
    }

    /** The in-page read of a shared image failed. */
    internal fun handleBlobShareFailed(id: Int) {
        if (pendingShares.take(id) == null) return
        toast(activity.getString(R.string.image_share_failed), long = true)
    }

    /** Drops image shares still waiting on the page (activity teardown). */
    internal fun release() {
        pendingShares.clear()
    }

    private fun blobShareScript(blobUrl: String, id: Int): String {
        val bridge = WebAppBridge.NAME
        return """
            (function () {
              function fail() {
                try { window.$bridge && $bridge.onImageShareFailed && $bridge.onImageShareFailed($id); } catch (e) {}
              }
              try {
                fetch(${JSONObject.quote(blobUrl)})
                  .then(function (r) { return r.blob(); })
                  .then(function (b) {
                    var fr = new FileReader();
                    fr.onloadend = function () {
                      try {
                        if (fr.error || !fr.result) { fail(); }
                        else if (window.$bridge && $bridge.onImageShareResult) {
                          $bridge.onImageShareResult(String(fr.result), $id);
                        } else { fail(); }
                      } catch (e) { fail(); }
                    };
                    fr.onerror = fail;
                    fr.readAsDataURL(b);
                  })
                  .catch(fail);
              } catch (e) { fail(); }
            })();
        """.trimIndent()
    }

    private fun shareFile(file: File, mime: String) {
        // The fetch/decode behind this ran on a worker: a share
        // that finished after the user left must not pop the
        // chooser up over whatever they went to (same guard as
        // the bridge file share in ShareOut.kt).
        if (activity.isFinishing || activity.isDestroyed) return
        try {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(Intent.createChooser(send, "Share"))
        } catch (e: Exception) {
            Log.e(TAG, "shareFile failed", e)
            toast("Share failed: ${e.message}", long = true)
        }
    }

    // ---- download -------------------------------------------------------------------------

    /** Fetches [url] and saves it into the public Download folder. */
    private fun downloadImage(url: String, source: WebView?) {
        // data: and blob: images have no network URL. The download pipeline already decodes them.
        // The menu has already shown "Downloading image...", so the pipeline skips its own start
        // toasts: the user sees that one and then "Saved to Download/...".
        val trimmed = url.trim()
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            val extension = FileNames.extensionForMime(FileNames.mimeOfDataUrl(trimmed)) ?: DEFAULT_EXTENSION
            activity.downloads.handleBlobDownload(
                "${SiteConfig.IMAGE_FILE_PREFIX}${System.currentTimeMillis()}.$extension",
                trimmed,
                announceStart = false,
            )
            return
        }
        if (trimmed.startsWith("blob:", ignoreCase = true)) {
            // Read in the view the image came from: a popup's blob
            // does not exist in the main page.
            val webView = source ?: activity.webViewOrNull
            if (webView != null) {
                // The disposition only carries the name; the extension is fixed from the payload's MIME type.
                val disposition = "attachment; filename=\"${SiteConfig.IMAGE_FILE_PREFIX}${System.currentTimeMillis()}\""
                activity.downloads.downloadBlobUrl(webView, trimmed, disposition, null, announceStart = false)
            } else {
                toast("Failed: page not ready", long = true)
            }
            return
        }
        activity.downloads.withStoragePermission { fetchAndSaveImage(url, source) }
    }

    private fun fetchAndSaveImage(url: String, source: WebView?) {
        fetchImage("image-download", url, source) { connection, mime ->
            val extension = FileNames.extensionForMime(mime) ?: DEFAULT_EXTENSION
            val fileName = "${SiteConfig.IMAGE_FILE_PREFIX}${System.currentTimeMillis()}.$extension"
            var savedTarget: DownloadFolder.Target? = null
            try {
                // Bounded like a file download (ShareCopy), and a
                // refused or failed save leaves no partial behind.
                val limit = ShareCopy.limitFor(folder.usableBytes())
                val declared = connection.contentLengthLong
                if (!ShareCopy.fits(declared, limit)) {
                    toast(activity.getString(R.string.image_no_room), long = true)
                    return@fetchImage
                }
                val total = connection.inputStream.use { input ->
                    val target = folder.open(fileName, mime)
                    savedTarget = target
                    target.stream.use { ShareCopy.copy(input, it, limit) }
                }
                if (total < 0) {
                    savedTarget?.let(folder::discard)
                    toast(activity.getString(R.string.image_no_room), long = true)
                    return@fetchImage
                }
                // Empty or short of the declared length is not a
                // saved image (ShareCopy.complete).
                if (!ShareCopy.complete(declared, total, connection.contentEncoding)) {
                    savedTarget?.let(folder::discard)
                    toast(activity.getString(R.string.image_incomplete), long = true)
                    return@fetchImage
                }
            } catch (e: Exception) {
                savedTarget?.let(folder::discard)
                throw e
            }
            val savedName = savedTarget?.name ?: fileName
            folder.scanLegacy(savedTarget?.legacyFile, mime)
            savedTarget?.let { activity.downloads.rememberSaved(savedName, mime, it) }
            toast("Saved to Download/$savedName", long = true)
        }
    }

    // ---- shared fetch ---------------------------------------------------------------------

    /**
     * Requests [url] on a worker thread with the WebView's cookies and calls
     * [onImage] with the open connection and the image MIME type. HTTP errors, web
     * pages in place of an image and exceptions are reported as toasts and never
     * reach [onImage].
     */
    private fun fetchImage(
        threadName: String,
        url: String,
        source: WebView?,
        onImage: (connection: HttpURLConnection, mime: String) -> Unit,
    ) {
        // Both are read on the UI thread, where WebView and CookieManager are safe to use.
        val cookies = CookieManager.getInstance().getCookie(url)
        val userAgent = (source ?: activity.webViewOrNull)?.settings?.userAgentString
            ?.takeIf { it.isNotEmpty() }
            ?: SiteConfig.USER_AGENT

        activity.downloads.runSaveWork(threadName) {
            var connection: HttpURLConnection? = null
            try {
                connection = openConnection(url, cookies, userAgent)
                val code = connection.responseCode
                if (code !in 200..299) {
                    toast("Failed: HTTP $code", long = true)
                    return@runSaveWork
                }
                val declared = connection.contentType
                    ?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
                // A web page in place of an image is an expired link or a login redirect.
                if (declared != null && declared.startsWith("text/html")) {
                    Log.e(TAG, "Image request got an HTML interstitial: $url")
                    toast("Failed: the server returned a web page", long = true)
                    return@runSaveWork
                }
                val mime = declared?.takeIf { it.startsWith("image/") } ?: DEFAULT_MIME
                onImage(connection, mime)
            } catch (e: Exception) {
                Log.e(TAG, "image request failed", e)
                toast("Failed: ${e.message}", long = true)
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun openConnection(url: String, cookies: String?, userAgent: String): HttpURLConnection {
        // java.net.URL tolerates surrounding whitespace, Uri.parse does not (v6.29 used URL only).
        val clean = url.trim()
        val scheme = Uri.parse(clean).scheme?.lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") { "unsupported image link (${scheme ?: "no scheme"})" }
        // Redirects are followed by hand (RedirectFetch) so the
        // site's cookies and the chat Referer never ride a hop to
        // another host or down to plain http.
        return RedirectFetch.open(clean) { connection, privateHeaders ->
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            if (privateHeaders && !cookies.isNullOrEmpty()) {
                connection.setRequestProperty("Cookie", cookies)
            }
            connection.setRequestProperty("User-Agent", userAgent)
            if (privateHeaders) {
                connection.setRequestProperty("Referer", SiteConfig.HOME_URL)
            }
            connection.setRequestProperty("Accept", "image/*,*/*")
            // Byte-exact image data: no transparent gzip around the file.
            connection.setRequestProperty("Accept-Encoding", "identity")
        }
    }

    /** Shows a toast from any thread. */
    private fun toast(message: String, long: Boolean = false) {
        activity.runOnUiThread {
            Toast.makeText(activity, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val TAG = SiteConfig.LOG_TAG

        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 60_000
        const val BLOB_SHARE_TIMEOUT_MS = 30_000L

        /** Used when the server names no image type, as in the Java original. */
        const val DEFAULT_MIME = "image/png"
        const val DEFAULT_EXTENSION = "png"
    }
}
