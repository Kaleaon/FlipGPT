package org.webgpt.app.webview

import org.webgpt.app.SiteConfig
import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilenameFilter
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Checks GitHub releases for a newer version of the app.
 *
 * When an update is available, the caller (SettingsActivity) shows it,
 * downloads the release APK in-app via SelfUpdater, verifies package +
 * newer versionCode + same signing certificate, and asks before handing
 * it to the system installer. If a release has no APK asset, the caller
 * falls back to opening the release page in the browser.
 */
object UpdateChecker {

    private const val TAG = "UpdateChecker"
    private const val REPO_API = "https://api.github.com/repos/${SiteConfig.RELEASES_REPO}/releases"
    private const val USER_AGENT = SiteConfig.UPDATER_USER_AGENT

    // A releases list is small JSON. Anything past this is not a
    // releases list worth holding whole in memory on a Go-edition
    // phone, whatever the server (or a redirect target) claims.
    private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024

    fun interface Callback {
        /**
         * @param updateAvailable true if a newer release exists on GitHub
         * @param latestVersion normalized version string (e.g. "1.1.0")
         * @param releaseUrl release page URL (browser fallback)
         * @param apkUrl direct APK asset URL, or null if the release has none
         * @param apkSize APK asset size in bytes, or -1 if unknown
         * @param errorMessage non-null if the check failed
         */
        fun onResult(
            updateAvailable: Boolean,
            latestVersion: String,
            releaseUrl: String?,
            apkUrl: String?,
            apkSize: Long,
            errorMessage: String?,
        )
    }

    /**
     * Fetches the GitHub releases and compares the latest stable tag with
     * [currentVersion]. [cb] is invoked on a worker thread.
     */
    @JvmStatic
    fun checkForUpdates(currentVersion: String, cb: Callback) {
        thread(name = "update-check") {
            val releases = try {
                JSONArray(download())
            } catch (e: Exception) {
                Log.e(TAG, "checkForUpdates failed", e)
                cb.onResult(false, currentVersion, null, null, -1, e.message)
                return@thread
            }
            if (releases.length() == 0) {
                cb.onResult(false, currentVersion, null, null, -1, "No releases found")
                return@thread
            }
            val latest = (0 until releases.length())
                .mapNotNull { releases.optJSONObject(it) }
                .firstOrNull { !it.optBoolean("prerelease", false) && !it.optBoolean("draft", false) }
            if (latest == null) {
                // Only pre-releases exist: report "no update" rather than nudging users onto them.
                cb.onResult(false, currentVersion, null, null, -1, null)
                return@thread
            }
            val latestVersion = normalizeVersion(latest.optString("tag_name", ""))
            val apk = apkAsset(latest)
            cb.onResult(
                compareVersions(latestVersion, currentVersion) > 0,
                latestVersion,
                latest.optString("html_url", "").ifEmpty { null },
                apk?.first,
                apk?.second ?: -1,
                null,
            )
        }
    }

    private fun download(): String {
        val conn = URL(REPO_API).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            // The API answers directly; a redirect would hand the
            // check to some other host, so it is an error here, not
            // a hop to follow. Error bodies are never read either:
            // the status alone is the failure, and an error page
            // has no size limit worth trusting.
            conn.instanceFollowRedirects = false
            if (conn.responseCode !in 200..299) {
                throw IOException("Update check failed (HTTP ${conn.responseCode})")
            }
            if (conn.contentLength > MAX_RESPONSE_BYTES) {
                throw IOException("Update check answer is too large")
            }
            return conn.inputStream.use { readCapped(it, MAX_RESPONSE_BYTES) }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Reads [input] as UTF-8, refusing past [maxBytes] bytes. The
     * cap counts bytes, not characters, and trips as soon as it is
     * crossed rather than after the whole body has landed. Pure
     * for JVM tests.
     */
    @JvmStatic
    fun readCapped(input: InputStream, maxBytes: Int): String {
        require(maxBytes >= 0) { "maxBytes must not be negative" }
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw IOException("Update check answer is too large")
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** The chosen APK asset as (download URL, size bytes), or null. */
    private fun apkAsset(release: JSONObject): Pair<String, Long>? {
        val assets = release.optJSONArray("assets") ?: return null
        val byName = mutableMapOf<String, JSONObject>()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            byName[asset.optString("name", "")] = asset
        }
        val chosen = chooseApkAssetName(byName.keys) ?: return null
        val asset = byName.getValue(chosen)
        val url = asset.optString("browser_download_url", "")
        if (url.isEmpty()) return null
        return url to asset.optLong("size", -1)
    }

    /**
     * Which release asset is the update APK: `app-release.apk` first,
     * then any FlipGPT-named APK, then any APK. Pure for JVM tests.
     */
    @JvmStatic
    fun chooseApkAssetName(names: Collection<String>): String? {
        val apks = names.filter { it.endsWith(".apk", ignoreCase = true) }
        return apks.firstOrNull { it.equals("app-release.apk", ignoreCase = true) }
            ?: apks.firstOrNull { it.contains("flipgpt", ignoreCase = true) }
            ?: apks.firstOrNull()
    }

    /**
     * Finds a leftover APK from the old in-app download flow. SettingsActivity
     * uses it to clean up stale files; the current flow creates none.
     */
    @JvmStatic
    fun findDownloadedApk(context: Context): File? =
        context.getExternalFilesDir(null)
            ?.listFiles(FilenameFilter { _, name -> name.startsWith("v") && name.endsWith(".apk") })
            ?.firstOrNull()

    /** "v6.18-release" -> "6.18", "v6.18" -> "6.18", "6.18" -> "6.18". */
    @JvmStatic
    fun normalizeVersion(tag: String?): String {
        var t = tag.orEmpty().trim()
        if (t.startsWith("v") || t.startsWith("V")) t = t.substring(1)
        val dash = t.indexOf('-')
        if (dash > 0) t = t.substring(0, dash)
        return t.trim()
    }

    /** Compares dotted version numbers component by component. Missing components count as 0. */
    @JvmStatic
    fun compareVersions(a: String, b: String): Int {
        val left = normalizeVersion(a).split('.')
        val right = normalizeVersion(b).split('.')
        for (i in 0 until maxOf(left.size, right.size)) {
            val l = left.getOrNull(i)?.let(::leadingNumber) ?: 0
            val r = right.getOrNull(i)?.let(::leadingNumber) ?: 0
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    /** "18rc1" -> 18, "x" -> 0. */
    private fun leadingNumber(s: String): Int = s.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
}
