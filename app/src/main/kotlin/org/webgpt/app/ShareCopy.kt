package org.webgpt.app

import java.io.InputStream
import java.io.OutputStream

/**
 * The size rules for copying a file shared into the app, reused for
 * streamed downloads and image fetches. Plain Kotlin, so the rules
 * can be checked without Android.
 *
 * The copy is a duplicate of a file already on the phone, made only so
 * it can be attached to the composer. It must never be the thing that
 * fills the phone: on a keypad phone with a nearly full internal
 * storage, an unbounded copy of a large shared video would eat the
 * last free bytes and break other apps, and a copy that failed halfway
 * left its partial file behind for the 48-hour sweep to find. A
 * download the server streams without end is the same hazard with a
 * network tap, so it copies under the same limit.
 */
internal object ShareCopy {

    /** Free space the copy always tries to leave behind, when there is room to. */
    const val RESERVE_BYTES = 32L * 1024 * 1024

    /**
     * How many bytes a shared-file copy may take from a volume with
     * [usableBytes] free. Leaves [RESERVE_BYTES] behind on a roomy
     * volume, a tenth of what is free on a nearly full one (so a small
     * file can still be shared from a tight phone), and refuses
     * nothing when the free space cannot be read (zero or less), which
     * keeps the old behaviour on a filesystem that will not say.
     */
    fun limitFor(usableBytes: Long): Long {
        if (usableBytes <= 0) return Long.MAX_VALUE
        val reserve = minOf(RESERVE_BYTES, usableBytes / 10)
        return usableBytes - reserve
    }

    /**
     * Whether a download declaring [declaredBytes] may start under
     * [maxBytes], so an obviously too-large file is refused before
     * any of it is written. An undeclared length (zero or less, as
     * HttpURLConnection reports it) says nothing and may start; the
     * copy itself still stops at the limit.
     */
    fun fits(declaredBytes: Long, maxBytes: Long): Boolean =
        declaredBytes <= 0 || declaredBytes <= maxBytes

    /**
     * Copies [input] to [output], writing at most [maxBytes]. Returns
     * the byte count, or -1 as soon as the source proves larger than
     * [maxBytes] (the output then holds exactly [maxBytes] and the
     * caller deletes it). A source of exactly [maxBytes] succeeds.
     * [shouldContinue] is asked before every chunk; once it says no
     * (a newer share superseded this copy) the copy stops and
     * returns -2, so the caller can delete the partial instead of
     * finishing a file nobody is waiting for any more.
     */
    fun copy(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long,
        shouldContinue: () -> Boolean = { true },
    ): Long {
        require(maxBytes >= 0) { "maxBytes must not be negative" }
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            if (!shouldContinue()) return -2L
            val read = input.read(buffer)
            if (read < 0) return total
            if (read == 0) continue
            val room = maxBytes - total
            if (read > room) {
                if (room > 0) output.write(buffer, 0, room.toInt())
                return -1L
            }
            output.write(buffer, 0, read)
            total += read
        }
    }
}
