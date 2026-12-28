package org.webgpt.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins the shared-file copy rules: the copy never takes the phone's
 * last free bytes, a source larger than the limit is refused without
 * writing past it, and a source exactly at the limit still copies.
 */
class ShareCopyTest {

    @Test
    fun limitLeavesTheReserveOnARoomyVolume() {
        val usable = 1024L * 1024 * 1024
        assertEquals(usable - ShareCopy.RESERVE_BYTES, ShareCopy.limitFor(usable))
    }

    @Test
    fun limitLeavesATenthOnANearlyFullVolume() {
        // 20 MiB free: a tenth (2 MiB) stays, not the whole reserve,
        // so a small shared file still gets through.
        val usable = 20L * 1024 * 1024
        assertEquals(usable - usable / 10, ShareCopy.limitFor(usable))
        assertEquals(9L, ShareCopy.limitFor(10L))
    }

    @Test
    fun unreadableFreeSpaceRefusesNothing() {
        assertEquals(Long.MAX_VALUE, ShareCopy.limitFor(0L))
        assertEquals(Long.MAX_VALUE, ShareCopy.limitFor(-1L))
    }

    @Test
    fun declaredLengthOverTheLimitIsRefusedUpFront() {
        assertEquals(true, ShareCopy.fits(100L, 100L))
        assertEquals(true, ShareCopy.fits(99L, 100L))
        assertEquals(false, ShareCopy.fits(101L, 100L))
        // Undeclared length (HttpURLConnection reports -1) may start;
        // the copy itself still stops at the limit.
        assertEquals(true, ShareCopy.fits(-1L, 100L))
        assertEquals(true, ShareCopy.fits(0L, 0L))
    }

    @Test
    fun emptyOrShortStreamedCopyIsNotComplete() {
        // Empty body is never a save, declared or not.
        assertEquals(false, ShareCopy.complete(-1L, 0L, null))
        assertEquals(false, ShareCopy.complete(0L, 0L, "identity"))
        assertEquals(false, ShareCopy.complete(100L, 0L, null))
        // Short of the declared length, unencoded: dropped mid-file.
        assertEquals(false, ShareCopy.complete(100L, 99L, null))
        assertEquals(false, ShareCopy.complete(100L, 99L, "identity"))
        assertEquals(false, ShareCopy.complete(100L, 99L, "IDENTITY"))
        // Whole file, undeclared length, or more than declared
        // (compressed anyway) all keep.
        assertEquals(true, ShareCopy.complete(100L, 100L, null))
        assertEquals(true, ShareCopy.complete(-1L, 1L, null))
        assertEquals(true, ShareCopy.complete(100L, 250L, null))
        // An encoded body is not judged against its wire length.
        assertEquals(true, ShareCopy.complete(100L, 99L, "gzip"))
        assertEquals(false, ShareCopy.complete(100L, 0L, "gzip"))
    }

    @Test
    fun copyUnderAndAtTheLimitSucceeds() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        for (limit in longArrayOf(data.size.toLong(), data.size + 1L, Long.MAX_VALUE)) {
            val out = ByteArrayOutputStream()
            assertEquals(data.size.toLong(), ShareCopy.copy(ByteArrayInputStream(data), out, limit))
            assertArrayEquals(data, out.toByteArray())
        }
        val empty = ByteArrayOutputStream()
        assertEquals(0L, ShareCopy.copy(ByteArrayInputStream(ByteArray(0)), empty, 0L))
        assertEquals(0, empty.size())
    }

    @Test
    fun copyOverTheLimitStopsAtTheLimit() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        assertEquals(-1L, ShareCopy.copy(ByteArrayInputStream(data), out, 150_000L))
        // Never writes past the limit, even mid-buffer.
        assertEquals(150_000, out.size())
        assertArrayEquals(data.copyOf(150_000), out.toByteArray())

        val none = ByteArrayOutputStream()
        assertEquals(-1L, ShareCopy.copy(ByteArrayInputStream(data), none, 0L))
        assertEquals(0, none.size())
    }

    @Test
    fun supersededCopyStopsAtTheNextChunk() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        // Refused from the start: nothing is read or written.
        val refused = ByteArrayOutputStream()
        assertEquals(
            -2L,
            ShareCopy.copy(ByteArrayInputStream(data), refused, Long.MAX_VALUE) { false },
        )
        assertEquals(0, refused.size())
        // Superseded after two chunks: the partial holds only those.
        var checks = 0
        val partial = ByteArrayOutputStream()
        assertEquals(
            -2L,
            ShareCopy.copy(ByteArrayInputStream(data), partial, Long.MAX_VALUE) { ++checks <= 2 },
        )
        assertEquals(2 * 64 * 1024, partial.size())
        // A copy nobody supersedes still runs to the end.
        val whole = ByteArrayOutputStream()
        assertEquals(
            data.size.toLong(),
            ShareCopy.copy(ByteArrayInputStream(data), whole, Long.MAX_VALUE) { true },
        )
        assertArrayEquals(data, whole.toByteArray())
    }
}
