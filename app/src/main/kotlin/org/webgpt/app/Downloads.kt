package org.webgpt.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.security.SecureRandom
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Everything that saves a file into the device's Download folder.
 *
 * Three kinds of download reach the WebView's download listener:
 * - data: URLs carry the whole payload, so they are decoded and saved directly;
 * - blob: URLs only exist inside the page, so the page reads them and hands the
 *   bytes to [WebAppBridge], which calls back into [handleBlobResult] or
 *   [handleBlobDownload];
 * - http(s) URLs are fetched natively with the WebView's cookies.
 *
 * Callbacks from the bridge and from the WebView arrive on the UI thread. The
 * actual saving runs on a worker thread.
 */
internal class Downloads(private val activity: MainActivity) {

    /** Reassembles large exports that the page sends in pieces. */
    val blobTransfers = BlobTransfers()

    private class PendingDownload(
        val url: String,
        val userAgent: String?,
        val contentDisposition: String?,
        val mimeType: String?,
    )

    /**
     * A blob: download waiting for the page to answer. [announceStart] carries the caller's
     * choice to the answer, which arrives later through [handleBlobResult].
     */
    private class PendingBlob(val filename: String, val announceStart: Boolean)

    private val folder = DownloadFolder(activity)

    /**
     * The saves that wait for the storage permission (Android 9 and below).
     * They queue behind one prompt instead of replacing each other, so a
     * second download started while the prompt is up cannot silently
     * discard the first.
     */
    private val pendingSaves = PendingActions()

    /**
     * Blob downloads waiting for the page to hand their bytes back,
     * each under its own id. A single slot lost the first of two
     * overlapping downloads and saved its bytes under the second
     * one's name; the id rides into the page and back so each
     * answer lands on the download that asked for it.
     */
    private val pendingBlobs = PendingBlobs<PendingBlob>()
    private val blobIds = SecureRandom()

    /**
     * The download/save jobs actually running. Each used to spawn
     * its own thread with its own free-space allowance, so any
     * number could run at once and together write past the
     * reserve each one checked alone. Two run at a time, the
     * rest queue (see [SaveWorkGate]); image fetches and the
     * bridge's file share go through the same gate via
     * [runSaveWork].
     */
    private val saveWork = SaveWorkGate()

    /**
     * Runs [work] on a worker thread when a slot is free, queues
     * it behind the running jobs, or refuses it past the queue
     * cap. Queued and refused jobs say so with a toast; the
     * caller announces a job that starts at once.
     */
    internal fun runSaveWork(
        name: String,
        queuedRes: Int = R.string.download_queued,
        fullRes: Int = R.string.download_too_many,
        work: () -> Unit,
    ): SaveWorkGate.Submit {
        val job = SaveWorkGate.Job(name, work)
        val result = saveWork.submit(job)
        when (result) {
            SaveWorkGate.Submit.RUN -> startSaveJob(job)
            SaveWorkGate.Submit.QUEUED ->
                toast(activity.getString(queuedRes))
            SaveWorkGate.Submit.FULL ->
                toast(activity.getString(fullRes), long = true)
        }
        return result
    }

    private fun startSaveJob(job: SaveWorkGate.Job) {
        thread(name = job.name) {
            try {
                job.work()
            } finally {
                // The next waiting job takes over this slot.
                saveWork.finish()?.let(::startSaveJob)
            }
        }
    }

    private val saveLock = Any()
    private var lastSaveAt = -BlobDedup.WINDOW_MS
    private var lastSaveFingerprint = 0L

    /** When the bridge last delivered a blob, to suppress the dead-URL fallback. */
    @Volatile
    private var lastBridgeSaveAt = -FALLBACK_SUPPRESS_MS

    fun attachTo(webView: WebView) {
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            onDownloadRequested(webView, url, userAgent, contentDisposition, mimeType)
        }
    }

    private fun onDownloadRequested(
        webView: WebView,
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
    ) {
        if (url.isNullOrEmpty()) return
        // A data: URL is the whole payload, so only its start goes to the log.
        Log.i(TAG, "Download requested: ${url.take(LOG_URL_CHARS)} (mime: $mimeType)")
        when {
            url.startsWith("data:") ->
                handleBlobDownload(FileNames.fromDownload(url, contentDisposition, mimeType), url)

            url.startsWith("blob:") -> {
                // The bridge may have saved this blob already. Fetching the dead
                // URL again would only add failure toasts after a good save.
                if (SystemClock.elapsedRealtime() - lastBridgeSaveAt < FALLBACK_SUPPRESS_MS) {
                    Log.i(TAG, "blob fallback suppressed")
                } else {
                    downloadBlobUrl(webView, url, contentDisposition, mimeType)
                }
            }

            else -> startDownload(PendingDownload(url, userAgent, contentDisposition, mimeType))
        }
    }

    // ---- blob: and data: URLs ----------------------------------------------------------

    /**
     * Reads a blob: URL through in-page JavaScript and receives the bytes as a data
     * URL on the bridge. This still works after the site called revokeObjectURL(),
     * because the injected hook delays the real revocation.
     *
     * With [announceStart] false the "Downloading..." toasts are skipped. The image menu
     * passes false because it has already shown "Downloading image...".
     */
    internal fun downloadBlobUrl(
        webView: WebView,
        blobUrl: String,
        contentDisposition: String?,
        mimeType: String?,
        announceStart: Boolean = true,
    ) {
        // A blob: URL carries no file name and the disposition is usually missing.
        // The extension is fixed later from the payload's MIME type.
        val filename = if (!contentDisposition.isNullOrEmpty()) {
            FileNames.fromDownload(blobUrl, contentDisposition, mimeType)
        } else {
            "download_${System.currentTimeMillis()}"
        }
        // The id is random, not a counter: the bridge is reachable
        // from page script, and a guessable id would let the page
        // answer a download it was never asked to read.
        var id = blobIds.nextInt()
        while (id == 0 || !pendingBlobs.add(id, PendingBlob(filename, announceStart))) {
            if (pendingBlobs.isFull) {
                toast(activity.getString(R.string.download_blob_waiting_full), long = true)
                return
            }
            id = blobIds.nextInt()
        }
        if (announceStart) toast("Downloading...")
        webView.evaluateJavascript(blobFetchScript(blobUrl, id), null)
        // If the bridge never answers (page navigated away, renderer killed), give up.
        webView.postDelayed({
            if (pendingBlobs.take(id) != null) {
                toast(
                    "Download did not complete. Try again from the left-softkey menu (Image actions for a picture).",
                    long = true,
                )
            }
        }, BLOB_TIMEOUT_MS)
    }

    private fun blobFetchScript(blobUrl: String, id: Int): String {
        val bridge = WebAppBridge.NAME
        return """
            (function () {
              function fail() {
                try { window.$bridge && $bridge.onBlobFailed && $bridge.onBlobFailed($id); } catch (e) {}
              }
              try {
                fetch(${JSONObject.quote(blobUrl)})
                  .then(function (r) { return r.blob(); })
                  .then(function (b) {
                    var fr = new FileReader();
                    fr.onloadend = function () {
                      try {
                        if (window.$bridge && $bridge.onBlobResult) { $bridge.onBlobResult(String(fr.result), $id); }
                        else { fail(); }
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

    /** The page delivered the bytes of the blob requested in [downloadBlobUrl]. */
    fun handleBlobResult(dataUrl: String, id: Int) {
        val pending = pendingBlobs.take(id) ?: return
        handleBlobDownload(pending.filename, dataUrl, pending.announceStart)
    }

    /** The in-page fetch of the blob failed. */
    fun handleBlobFailed(id: Int) {
        if (pendingBlobs.take(id) == null) return
        toast("Can't download directly. Try again from the left-softkey menu (Image actions for a picture).", long = true)
    }

    /**
     * Saves a payload that arrived as a data URL ("data:mime;base64,...") with a
     * suggested [name]. The extension is corrected from the payload's real MIME
     * type, since exports such as PDF, Word and Markdown often come without one.
     * With [announceStart] false the "Downloading <name>..." toast is skipped; the final
     * "Saved to Download/<name>" toast always appears.
     */
    fun handleBlobDownload(name: String?, dataUrl: String?, announceStart: Boolean = true) {
        if (dataUrl == null || !dataUrl.startsWith("data:")) return
        val comma = dataUrl.indexOf(',')
        if (comma < 0) return

        Log.i(TAG, "blob download reached: $name")

        // Only the ;base64 form decodes. A percent-encoded data URL
        // or an empty payload used to be fed to the decoder anyway
        // and surface as a bare "Download failed" (or an empty file
        // in Download); refuse it plainly, before anything is named
        // or written. The size ceiling is the free-space limit,
        // checked in saveBase64 once the save actually runs. A
        // refused payload records nothing: it must not mark the
        // dedup slot (or suppress the blob fallback) for a real
        // download that follows it.
        if (ShareFileData.reject(dataUrl, Long.MAX_VALUE) != null) {
            toast(activity.getString(R.string.download_unreadable), long = true)
            return
        }

        // The anchor-click hook and the download listener can deliver
        // the same blob. Only the same payload counts (BlobDedup):
        // matching on length alone silently dropped a different
        // download that happened to be the same size.
        if (isRecentDuplicate(dataUrl)) {
            Log.i(TAG, "blob duplicate skipped: $name")
            return
        }
        lastBridgeSaveAt = SystemClock.elapsedRealtime()

        val mime = FileNames.mimeOfDataUrl(dataUrl)
        val baseName = FileNames.sanitize(name?.takeIf { it.isNotEmpty() } ?: "download_${System.currentTimeMillis()}")
        val filename = withMimeExtension(baseName, mime)
        if (announceStart) toast("Downloading $filename...")
        val base64 = dataUrl.substring(comma + 1)
        withStoragePermission { saveBase64(base64, filename, mime) }
    }

    /**
     * Saves [text] as a plain-text file in the Download folder (the
     * keypad menu's Save chat as text file). Same folder, permission
     * gate and "Saved to Download/..." toast as a blob download, so a
     * saved chat lands where every other save does.
     */
    fun saveTextFile(fileName: String, text: String) {
        withStoragePermission {
            runSaveWork("text-save") {
                var target: DownloadFolder.Target? = null
                try {
                    val opened = folder.open(fileName, "text/plain")
                    target = opened
                    opened.stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    folder.scanLegacy(opened.legacyFile, "text/plain")
                    rememberSaved(opened.name, "text/plain", opened)
                    toast("Saved to Download/${opened.name}", long = true)
                } catch (e: Exception) {
                    target?.let(folder::discard)
                    Log.e(TAG, "saving text file failed", e)
                    toast("Save failed: ${e.message}", long = true)
                }
            }
        }
    }

    private fun isRecentDuplicate(dataUrl: String): Boolean = synchronized(saveLock) {
        val now = SystemClock.elapsedRealtime()
        val fingerprint = BlobDedup.fingerprint(dataUrl)
        if (BlobDedup.isDuplicate(lastSaveAt, lastSaveFingerprint, now, fingerprint)) {
            return true
        }
        lastSaveAt = now
        lastSaveFingerprint = fingerprint
        false
    }

    private fun saveBase64(base64: String, fileName: String, mime: String) {
        runSaveWork("blob-save") {
            var target: DownloadFolder.Target? = null
            try {
                // A blob export can reassemble to ~120 MB in memory
                // (BlobTransfers); writing it out used to ignore the
                // free space entirely, unlike a streamed download,
                // so it could take the phone's last bytes before
                // failing. Estimate the decoded size from the base64
                // length and refuse before decoding or opening.
                val limit = ShareCopy.limitFor(folder.usableBytes())
                if (ShareFileData.decodedSize(base64) > limit) {
                    toast(activity.getString(R.string.download_no_room), long = true)
                    return@runSaveWork
                }
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                if (bytes.isEmpty()) {
                    toast(activity.getString(R.string.download_unreadable), long = true)
                    return@runSaveWork
                }
                if (bytes.size.toLong() > limit) {
                    toast(activity.getString(R.string.download_no_room), long = true)
                    return@runSaveWork
                }
                val opened = folder.open(fileName, knownMime(mime))
                target = opened
                opened.stream.use { it.write(bytes) }
                folder.scanLegacy(opened.legacyFile, mime)
                rememberSaved(opened.name, mime, opened)
                toast("Saved to Download/${opened.name}", long = true)
            } catch (e: Exception) {
                target?.let(folder::discard)
                Log.e(TAG, "saving blob failed", e)
                toast("Download failed: ${e.message}", long = true)
            }
        }
    }

    // ---- http(s) downloads --------------------------------------------------------------

    private fun startDownload(download: PendingDownload) = withStoragePermission {
        val fileName = FileNames.fromDownload(download.url, download.contentDisposition, download.mimeType)
        val cookies = CookieManager.getInstance().getCookie(download.url)
        // Queued/refused jobs toast from runSaveWork; only a job
        // starting at once is announced as downloading.
        if (runSaveWork("download") { downloadBlocking(download, cookies, fileName) } ==
            SaveWorkGate.Submit.RUN
        ) {
            toast("Downloading: $fileName")
        }
    }

    /**
     * Runs [action] once the app may write into the Download folder. From Android 10
     * the folder needs no permission. On Android 9 and below the action waits for the
     * user's answer to the prompt: it runs on yes, and a denial shows a toast instead.
     * Call it on the UI thread, before any file is touched.
     */
    fun withStoragePermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            action()
            return
        }
        when (pendingSaves.add(action)) {
            PendingActions.Add.PROMPT -> ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                RequestCodes.STORAGE_FOR_DOWNLOAD,
            )
            // A prompt is already up for the saves ahead of this one;
            // its answer runs this save too.
            PendingActions.Add.QUEUED -> Unit
            PendingActions.Add.FULL ->
                toast(activity.getString(R.string.download_waiting_full), long = true)
        }
    }

    fun onRequestPermissionsResult(requestCode: Int, grantResults: IntArray) {
        if (requestCode != RequestCodes.STORAGE_FOR_DOWNLOAD) return
        val saves = pendingSaves.drain()
        if (saves.isEmpty()) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            saves.forEach { it() }
        } else {
            toast("Download cancelled — storage permission was denied", long = true)
        }
    }

    /** Drops saves still waiting on a prompt (activity teardown). */
    fun release() {
        pendingSaves.clear()
        pendingBlobs.clear()
        saveWork.clear()
    }

    /** Fetches [download] with the WebView's cookies and saves it. Runs on a worker thread. */
    private fun downloadBlocking(download: PendingDownload, cookies: String?, fileName: String) {
        var connection: HttpURLConnection? = null
        var savedTarget: DownloadFolder.Target? = null
        var completed = false
        try {
            connection = openConnection(download, cookies)
            val code = connection.responseCode
            if (code !in 200..299) {
                toast("Download failed: HTTP $code", long = true)
                return
            }

            val fallbackMime = download.mimeType ?: FileNames.DEFAULT_MIME
            val mime = connection.contentType
                ?.takeIf { '/' in it }
                ?.substringBefore(';')?.trim()
                ?: fallbackMime

            // After redirects, the final response's Content-Disposition is authoritative.
            val headerName = FileNames.fromDisposition(connection.getHeaderField("Content-Disposition"))
                ?.takeIf { it.isNotBlank() }
                ?.let(FileNames::sanitize)
            val name = headerName ?: fileName

            // A web page in answer to a non-HTML download is an error or login page.
            // Saving it would write HTML into a file named like the download.
            if (mime.startsWith("text/html", ignoreCase = true) &&
                !name.endsWith(".html", ignoreCase = true) && !name.endsWith(".htm", ignoreCase = true)
            ) {
                Log.e(TAG, "Download got HTML interstitial for $name")
                toast("Download failed: the server returned a web page (link may have expired)", long = true)
                return
            }

            val displayName = withMimeExtension(name, mime)
            // The server chooses how much it sends, so the copy runs
            // under the same free-space limit as a shared-file copy
            // (ShareCopy): a download must never take the phone's
            // last free bytes. A declared length over the limit is
            // refused before anything is written.
            val limit = ShareCopy.limitFor(folder.usableBytes())
            val declared = connection.contentLengthLong
            if (!ShareCopy.fits(declared, limit)) {
                toast(activity.getString(R.string.download_no_room), long = true)
                return
            }
            val total = connection.inputStream.use { input ->
                val target = folder.open(displayName, knownMime(mime))
                savedTarget = target
                target.stream.use { ShareCopy.copy(input, it, limit) }
            }
            if (total < 0) {
                savedTarget?.let(folder::discard)
                savedTarget = null
                toast(activity.getString(R.string.download_no_room), long = true)
                return
            }
            // An empty answer, or fewer bytes than the server
            // declared, is a dropped/expired download — not a save.
            // Discard it instead of toasting Saved over a zero-byte
            // or truncated file (ShareCopy.complete).
            if (!ShareCopy.complete(declared, total, connection.contentEncoding)) {
                savedTarget?.let(folder::discard)
                savedTarget = null
                toast(activity.getString(R.string.download_incomplete), long = true)
                return
            }
            completed = true
            val savedName = savedTarget?.name ?: displayName
            Log.i(TAG, "Downloaded $total bytes ($savedName)")
            folder.scanLegacy(savedTarget?.legacyFile, mime)
            savedTarget?.let { rememberSaved(savedName, mime, it) }
            toast("Saved to Download/$savedName", long = true)
        } catch (e: Exception) {
            // A partial file must not sit in Download looking finished.
            if (!completed) savedTarget?.let(folder::discard)
            Log.e(TAG, "Download failed", e)
            toast("Download failed: ${e.message}", long = true)
        } finally {
            connection?.disconnect()
        }
    }

    private fun openConnection(download: PendingDownload, cookies: String?): HttpURLConnection {
        val scheme = Uri.parse(download.url).scheme?.lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") { "unsupported link" }
        val agent = download.userAgent?.takeIf { it.isNotEmpty() } ?: SiteConfig.USER_AGENT
        // Redirects are followed by hand (RedirectFetch) so the
        // site's cookies and the chat Referer never ride a hop to
        // another host or down to plain http.
        return RedirectFetch.open(download.url) { connection, privateHeaders ->
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", agent)
            if (privateHeaders && !cookies.isNullOrEmpty()) {
                connection.setRequestProperty("Cookie", cookies)
            }
            connection.setRequestProperty("Accept", "*/*")
            if (privateHeaders) {
                connection.setRequestProperty("Referer", SiteConfig.HOME_URL)
            }
            // Byte-exact downloads: no transparent gzip around a binary file.
            connection.setRequestProperty("Accept-Encoding", "identity")
        }
    }

    /** [mime] if it names a specific type, null for the generic or an unknown one. */
    private fun knownMime(mime: String): String? =
        mime.takeIf { it != FileNames.DEFAULT_MIME && FileNames.extensionForMime(it) != null }

    /**
     * Gives [name] the extension that belongs to [mime]. A short existing extension
     * (up to four characters) is treated as the wrong one and replaced, while a
     * name such as "report.v2" keeps its dot. A generic MIME type changes nothing.
     */
    private fun withMimeExtension(name: String, mime: String): String {
        val extension = knownMime(mime)?.let(FileNames::extensionForMime) ?: return name
        if (name.endsWith(".$extension", ignoreCase = true)) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0 && name.length - dot <= MAX_EXTENSION_WITH_DOT) name.substring(0, dot) else name
        return "$base.$extension"
    }

    /**
     * Remembers a finished save so the keypad menu's Open last saved
     * file can reopen it without a file-manager hunt. Only the one
     * newest save is kept; a location that cannot be packed (see
     * [LastSavedFile]) leaves the previous entry alone.
     */
    internal fun rememberSaved(name: String, mime: String?, target: DownloadFolder.Target) {
        val location = target.uri?.toString() ?: target.legacyFile?.absolutePath ?: return
        val packed = LastSavedFile.pack(name, mime, location) ?: return
        activity.appPrefs.edit().putString(App.PREF_LAST_SAVED_FILE, packed).apply()
    }

    /** Shows a toast from any thread. */
    private fun toast(message: String, long: Boolean = false) {
        activity.runOnUiThread {
            Toast.makeText(activity, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val TAG = SiteConfig.LOG_TAG

        const val BLOB_TIMEOUT_MS = 30_000L
        const val FALLBACK_SUPPRESS_MS = 8_000L
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 60_000
        const val LOG_URL_CHARS = 100

        /** ".html" is 5 characters including the dot. */
        const val MAX_EXTENSION_WITH_DOT = 5
    }
}
