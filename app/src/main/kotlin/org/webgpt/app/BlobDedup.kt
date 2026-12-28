package org.webgpt.app

/**
 * Whether a blob payload arriving now is the same download the
 * anchor-click hook and the download listener both delivered.
 * Plain Kotlin, so the rule can be checked without Android.
 *
 * The match used to be length alone: two different downloads of
 * the same size inside the window — two generated images, an
 * export re-run after a same-length edit — and the second was
 * silently dropped, with nothing on screen to say it never
 * saved. The fingerprint mixes the length with samples from
 * across the payload, so the double delivery of one download
 * (byte for byte the same data URL) still matches, while a
 * different payload of the same length does not. Sampling keeps
 * this cheap on the UI thread: a large export's data URL can run
 * to ~120 MB of text, and hashing all of it to save one file
 * would freeze the keypad far longer than the save itself.
 */
internal object BlobDedup {

    /** How soon after the first delivery a repeat counts as the same download. */
    const val WINDOW_MS = 4_000L

    /** Characters read from each sample window. */
    private const val SAMPLE_CHARS = 256

    /**
     * A cheap identity for [dataUrl]: its length plus FNV-1a over
     * windows at the start, quarter, middle, three-quarter and
     * end. The same string always fingerprints the same; a
     * different payload of the same length differs unless every
     * sampled window also matches.
     */
    fun fingerprint(dataUrl: String): Long {
        var hash = FNV_OFFSET
        hash = mix(hash, dataUrl.length.toLong())
        val starts = intArrayOf(
            0,
            dataUrl.length / 4,
            dataUrl.length / 2,
            dataUrl.length * 3 / 4,
            maxOf(0, dataUrl.length - SAMPLE_CHARS),
        )
        for (start in starts) {
            val end = minOf(dataUrl.length, start + SAMPLE_CHARS)
            for (i in start until end) {
                hash = mix(hash, dataUrl[i].code.toLong())
            }
            // Window boundaries are part of the identity, so a
            // payload cannot match by shifting the same text.
            hash = mix(hash, end.toLong())
        }
        return hash
    }

    /**
     * True only for the same fingerprint inside the window. A
     * first delivery (last time before boot, fingerprint unset)
     * and a repeat after the window are both real downloads: the
     * user may legitimately save the same file twice.
     */
    fun isDuplicate(
        lastAtMs: Long,
        lastFingerprint: Long,
        nowMs: Long,
        fingerprint: Long,
    ): Boolean =
        fingerprint == lastFingerprint && nowMs - lastAtMs in 0 until WINDOW_MS

    private fun mix(hash: Long, value: Long): Long =
        (hash xor value) * FNV_PRIME

    private const val FNV_OFFSET = -3750763034362895579L // 0xcbf29ce484222325
    private const val FNV_PRIME = 1099511628211L // 0x100000001b3
}
