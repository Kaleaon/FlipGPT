package org.webgpt.app

import android.app.Activity
import android.content.Intent
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread

private const val TAG = SiteConfig.LOG_TAG

/**
 * Opens the system share sheet with [text] and/or [url]. A message
 * past [PageText]'s ceiling is refused whole with a toast: it
 * cannot cross to another app in an intent, and truncating a
 * share silently would send something the sender never wrote.
 */
internal fun Activity.shareText(text: String?, url: String?) {
    when (PageText.shareAction(text, url)) {
        PageText.Share.EMPTY -> return
        PageText.Share.TOO_LARGE -> {
            longToast(getString(R.string.page_share_text_too_large, PageText.shareChars(text, url)))
            return
        }
        PageText.Share.SHARE -> Unit
    }
    val message = listOfNotNull(
        text?.takeIf { it.isNotEmpty() },
        url?.takeIf { it.isNotEmpty() },
    ).joinToString("\n")
    try {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(Intent.createChooser(send, "Share"))
    } catch (e: Exception) {
        Log.e(TAG, "shareText failed", e)
        Toast.makeText(this, "Share failed", Toast.LENGTH_SHORT).show()
    }
}

/**
 * Decodes [dataUrl] into the cache directory and shares the file through
 * FileProvider. The decoding runs on a background thread.
 *
 * The cache name carries the sweep prefix and a stamp (see
 * [ShareFileData.cacheName]): under the page's display name alone the
 * file matched no sweep prefix and stayed on the phone for good, and
 * a repeat share overwrote the copy a receiving app might still be
 * reading. Payloads that are not base64, are empty, or decode past
 * the size cap are refused with a toast instead of silently doing
 * nothing or loading the whole blob into memory first.
 */
internal fun Activity.shareFile(title: String?, dataUrl: String?, fileName: String?, mime: String?) {
    Log.i(TAG, "shareFile reached: $fileName")
    // The bridge calls this off the UI thread, so toasts post back.
    when (ShareFileData.reject(dataUrl)) {
        ShareFileData.Reject.TOO_LARGE -> {
            runOnUiThread { longToast(getString(R.string.share_file_too_large)) }
            return
        }
        ShareFileData.Reject.NOT_A_DATA_URL,
        ShareFileData.Reject.NOT_BASE64,
        ShareFileData.Reject.EMPTY -> {
            runOnUiThread { longToast(getString(R.string.share_file_unreadable)) }
            return
        }
        null -> Unit
    }
    val payload = dataUrl!!.substring(dataUrl.indexOf(',') + 1)

    thread(name = "share-file") {
        try {
            val realMime = ShareFileData.normalizeMime(mime, FileNames.mimeOfDataUrl(dataUrl!!))
            val extension = FileNames.extensionForMime(realMime)
            var name = FileNames.sanitizeShared(fileName?.takeIf { it.isNotEmpty() } ?: "shared_file")
            if (extension != null && !name.lowercase(Locale.ROOT).endsWith(".$extension")) {
                name += ".$extension"
            }
            // The share cap bounds memory; the cache volume's free
            // space bounds the write, as on every other save path,
            // so a shared file cannot take the phone's last bytes.
            val limit = ShareCopy.limitFor(cacheDir.usableSpace)
            if (ShareFileData.decodedSize(payload) > limit) {
                runOnUiThread { longToast(getString(R.string.share_file_no_room)) }
                return@thread
            }
            val bytes = Base64.decode(payload, Base64.DEFAULT)
            if (bytes.isEmpty()) {
                runOnUiThread { longToast(getString(R.string.share_file_unreadable)) }
                return@thread
            }
            if (bytes.size.toLong() > limit) {
                runOnUiThread { longToast(getString(R.string.share_file_no_room)) }
                return@thread
            }
            val file = File(cacheDir, ShareFileData.cacheName(name, System.currentTimeMillis()))
            try {
                file.writeBytes(bytes)
            } catch (e: Exception) {
                // A failed write must not leave a partial cache file
                // for the sweep to find days later.
                file.delete()
                throw e
            }
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            runOnUiThread {
                try {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = realMime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        // An overlong caption is dropped, never the file.
                        PageText.shareTitle(title)?.let { putExtra(Intent.EXTRA_TEXT, it) }
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(Intent.createChooser(send, "Share"))
                } catch (e: Exception) {
                    Log.e(TAG, "shareFile intent failed", e)
                    longToast("Share failed: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "shareFile failed", e)
            runOnUiThread { longToast("Share failed: ${e.message}") }
        }
    }
}
