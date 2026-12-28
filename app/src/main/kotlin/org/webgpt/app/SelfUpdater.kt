package org.webgpt.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * In-app self-update (Joe, Dec 24, 2026): download the newer release APK,
 * verify it really is this app signed by the same key, then ask before
 * handing it to the system installer. Nothing installs silently: the
 * caller shows a D-pad dialog after verification, and the system
 * installer asks again on its own screen.
 *
 * Verification is the safety gate, not the download source: package name
 * must match this app, versionCode must be newer than the installed
 * build, and the signing-certificate set must match the installed app's
 * exactly. A tampered or differently-signed APK is deleted, never
 * offered for install. (This is also why a persistent release signing
 * key matters: debug-signed builds only update over builds signed with
 * the same debug key.)
 */
object SelfUpdater {

    private const val TAG = "SelfUpdater"
    private const val APK_MIME = "application/vnd.android.package-archive"

    // One download at a time, process-wide: Settings' busy flag is
    // per-activity, so leaving and reopening Settings mid-download
    // used to allow a second download into the same cache folder
    // and .part file as the first. See UpdateFlight.
    private val flight = UpdateFlight()

    /** A downloaded APK that passed every verification check. */
    data class Verified(val file: File, val versionName: String, val versionCode: Long)

    sealed interface Result {
        data class Ok(val verified: Verified) : Result
        data class Failed(val reason: String) : Result
    }

    /**
     * Downloads [apkUrl] into the app cache, verifies it, and reports on
     * a worker thread. [onProgress] gets 0..100 (or -1 when the server
     * gives no length) on the worker thread; the caller hops to the UI.
     * When a download is already running this one does not start:
     * [onDone] is called at once, on the caller's thread, with the
     * refusal, and the running download is left untouched.
     */
    fun downloadAndVerify(
        context: Context,
        apkUrl: String,
        expectedSize: Long,
        onProgress: (Int) -> Unit,
        onDone: (Result) -> Unit,
    ) {
        val appContext = context.applicationContext
        val token = flight.tryBegin()
        if (token == null) {
            onDone(
                Result.Failed(
                    appContext.getString(R.string.update_already_downloading)
                )
            )
            return
        }
        try {
            thread(name = "self-update") {
                try {
                    val result = try {
                        val file = download(appContext, apkUrl, expectedSize, onProgress)
                        verify(appContext, file)
                    } catch (e: Exception) {
                        Log.e(TAG, "self-update failed", e)
                        Result.Failed(e.message ?: e.javaClass.simpleName)
                    }
                    onDone(result)
                } finally {
                    flight.finish(token)
                }
            }
        } catch (e: Exception) {
            // The worker never started; free the slot instead of
            // refusing every later download until the app restarts.
            flight.finish(token)
            Log.e(TAG, "self-update failed to start", e)
            onDone(Result.Failed(e.message ?: e.javaClass.simpleName))
        }
    }

    private fun download(
        context: Context,
        apkUrl: String,
        expectedSize: Long,
        onProgress: (Int) -> Unit,
    ): File {
        require(apkUrl.startsWith("https://")) { "Update link is not HTTPS" }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clear any earlier attempt so a stale APK can never be installed.
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "flipgpt-update.apk.part")
        // Redirects are followed by hand (RedirectFetch) and must
        // stay https: GitHub's release download redirects to its
        // storage host, and that hop must not be able to drop the
        // APK download to plain http. (The signer check in verify
        // is still the gate; this keeps the bytes encrypted too.)
        val conn = RedirectFetch.open(apkUrl, httpsOnly = true) { connection, _ ->
            connection.setRequestProperty("User-Agent", SiteConfig.UPDATER_USER_AGENT)
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Download failed (HTTP ${conn.responseCode})")
            }
            // getContentLengthLong is API 24+; minSdk is 21.
            val reported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                conn.contentLengthLong
            } else {
                conn.contentLength.toLong()
            }
            val total = when {
                expectedSize > 0 -> expectedSize
                reported > 0 -> reported
                else -> -1L
            }
            // The APK ceiling alone could still fill a nearly
            // full phone, so the download also stays inside the
            // free-space limit other streamed saves use.
            val limit = UpdateDownload.limitFor(dir.usableSpace)
            fun overLimit(): IllegalStateException = IllegalStateException(
                if (UpdateDownload.shortOfRoom(limit)) {
                    "Not enough free space for the update"
                } else {
                    "Update file is too large"
                }
            )
            if (total > limit) throw overLimit()
            var done = 0L
            var lastPercent = -2
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        done += read
                        if (done > limit) throw overLimit()
                        output.write(buffer, 0, read)
                        val percent = UpdateDownload.percent(done, total)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }
            }
            if (expectedSize > 0 && done != expectedSize) {
                throw IllegalStateException("Download incomplete ($done of $expectedSize bytes)")
            }
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            conn.disconnect()
        }
        val apk = File(dir, "flipgpt-update.apk")
        if (!part.renameTo(apk)) {
            part.delete()
            throw IllegalStateException("Could not finish the download")
        }
        return apk
    }

    /** Package, newer-version and same-signer checks. Deletes on failure. */
    private fun verify(context: Context, file: File): Result {
        fun fail(reason: String): Result {
            file.delete()
            return Result.Failed(reason)
        }
        val pm = context.packageManager
        val archive = packageArchiveInfo(pm, file)
            ?: return fail("Downloaded file is not a readable APK")
        if (archive.packageName != context.packageName) {
            return fail("Update is for a different app (${archive.packageName})")
        }
        val installed = installedInfo(pm, context.packageName)
            ?: return fail("Could not read the installed app")
        val newCode = versionCodeOf(archive)
        if (newCode <= versionCodeOf(installed)) {
            return fail("Downloaded build is not newer than this one")
        }
        val archiveSigners = signerDigests(archive)
        if (archiveSigners.isEmpty() || archiveSigners != signerDigests(installed)) {
            return fail("Update signature does not match this app — not installing")
        }
        return Result.Ok(
            Verified(file, archive.versionName ?: "?", newCode)
        )
    }

    @Suppress("DEPRECATION")
    private fun packageArchiveInfo(pm: PackageManager, file: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
        }

    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager, packageName: String): PackageInfo? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    @Suppress("DEPRECATION")
    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else info.versionCode.toLong()

    /** SHA-256 of each signing certificate, as a set (order-free compare). */
    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> {
        val certs: List<ByteArray> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.map { it.toByteArray() } ?: emptyList()
        } else {
            info.signatures?.map { it.toByteArray() } ?: emptyList()
        }
        return certs.map { bytes ->
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    /** True when Android will let this app hand an APK to the installer. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** System screen where the user allows installs from this app. */
    fun unknownSourcesSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )

    /** Hands the verified APK to the system installer (which asks again). */
    fun installIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
