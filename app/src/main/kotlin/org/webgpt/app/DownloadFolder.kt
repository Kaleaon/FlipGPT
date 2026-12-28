package org.webgpt.app

import android.content.ContentValues
import android.media.MediaScannerConnection
import android.os.Build
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Writes new files into the public Download folder: through MediaStore on
 * Android 10 and later, as plain files below that. Every save in the app goes
 * through here (file downloads, blob exports, images).
 */
internal class DownloadFolder(private val activity: MainActivity) {

    /**
     * Where a file is written. [uri] is the MediaStore address on
     * Android 10 and later; [legacyFile] is set below that. One of
     * the two always names the saved file, so it can be reopened.
     * [name] is the name the file actually lands under, which on the
     * legacy path steps aside from an earlier save of the same name
     * instead of truncating it.
     */
    class Target(
        val stream: OutputStream,
        val legacyFile: File?,
        val uri: Uri? = null,
        val name: String = legacyFile?.name ?: "",
    )

    /** Free bytes on the volume the Download folder lives on. */
    fun usableBytes(): Long = Environment.getExternalStorageDirectory().usableSpace

    /** Opens an output stream for a new file. [mime] is left out of the entry when it is null. */
    fun open(displayName: String, mime: String?): Target {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                if (mime != null) put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val resolver = activity.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val item = resolver.insert(collection, values) ?: throw IOException("Failed to create download entry")
            val stream = resolver.openOutputStream(item)
            if (stream == null) {
                // The entry already exists; do not leave an empty
                // download behind for a save that never started.
                runCatching { resolver.delete(item, null, null) }
                throw IOException("Failed to open output stream")
            }
            return Target(stream, null, item, displayName)
        }
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        val name = FileNames.uniqueName(displayName) { File(dir, it).exists() }
        val file = File(dir, name)
        return Target(FileOutputStream(file), file, name = name)
    }

    /**
     * Deletes a target whose save failed or was refused, so a partial
     * file never sits in Download looking like a finished one. Call
     * after the stream is closed. Best effort: a delete that fails
     * is logged, never thrown over the original failure.
     */
    fun discard(target: Target) {
        runCatching {
            when {
                target.uri != null -> activity.contentResolver.delete(target.uri, null, null)
                target.legacyFile != null -> target.legacyFile.delete()
            }
        }.onFailure { Log.w(SiteConfig.LOG_TAG, "discarding partial download failed", it) }
    }

    /** Below Android 10 the file bypasses MediaStore, so tell the media scanner about it. */
    fun scanLegacy(file: File?, mime: String) {
        if (file == null) return
        runCatching {
            MediaScannerConnection.scanFile(activity, arrayOf(file.absolutePath), arrayOf(mime), null)
        }.onFailure { Log.w(SiteConfig.LOG_TAG, "MediaScanner failed", it) }
    }
}
