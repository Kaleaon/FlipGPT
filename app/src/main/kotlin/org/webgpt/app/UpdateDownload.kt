package org.webgpt.app

/**
 * The size rules for downloading an update APK into the cache.
 * Plain Kotlin, so the rules can be checked without Android.
 *
 * The APK has its own ceiling, but that ceiling alone is not
 * enough on a nearly full phone: a download allowed up to the
 * ceiling could still take the last free bytes and break other
 * apps before it failed. So the download also stays inside the
 * same free-space limit streamed downloads and shared-file
 * copies already use ([ShareCopy.limitFor]), whichever is
 * smaller.
 */
internal object UpdateDownload {

    /** Largest update APK the downloader will accept, in bytes. */
    const val MAX_APK_BYTES = 100L * 1024 * 1024

    /**
     * How many bytes an update download may write to a volume
     * with [usableBytes] free: the APK ceiling on a roomy
     * volume, the free-space limit on a tight one. Unreadable
     * free space (zero or less) leaves the ceiling in charge,
     * matching [ShareCopy.limitFor].
     */
    fun limitFor(usableBytes: Long): Long =
        minOf(MAX_APK_BYTES, ShareCopy.limitFor(usableBytes))

    /**
     * Whether refusing [limitBytes] means the phone is short of
     * room (rather than the update simply being over its own
     * ceiling), so the failure message can say which.
     */
    fun shortOfRoom(limitBytes: Long): Boolean = limitBytes < MAX_APK_BYTES

    /**
     * Download progress as a percentage, or -1 when the total
     * is unknown. A server that understates its length must not
     * push the readout past 100 while bytes are still arriving.
     */
    fun percent(doneBytes: Long, totalBytes: Long): Int {
        if (totalBytes <= 0) return -1
        if (doneBytes <= 0) return 0
        return minOf(100L, doneBytes * 100 / totalBytes).toInt()
    }
}
