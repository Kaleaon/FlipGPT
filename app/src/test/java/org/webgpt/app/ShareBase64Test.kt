package org.webgpt.app

import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * Pins the streamed shared-file encoding: joining chunk encodes
 * gives exactly the whole-file base64 (padding only at the very
 * end), short reads from the stream do not split a chunk early,
 * and a chunk size that could pad mid-stream is refused.
 */
class ShareBase64Test {

    private fun encode(data: ByteArray, chunkBytes: Int = 12, expected: Long = data.size.toLong()): String =
        ShareBase64.encode(ByteArrayInputStream(data), expected, chunkBytes) { bytes, length ->
            Base64.getEncoder().encodeToString(bytes.copyOf(length))
        }

    @Test
    fun streamedMatchesWholeFileEncode() {
        // Sizes around the chunk edge and every padding remainder.
        for (size in intArrayOf(0, 1, 2, 3, 11, 12, 13, 24, 25, 100_003)) {
            val data = ByteArray(size) { (it % 251).toByte() }
            assertEquals(
                "size $size",
                Base64.getEncoder().encodeToString(data),
                encode(data),
            )
        }
    }

    @Test
    fun shortReadsDoNotPadMidStream() {
        val data = ByteArray(1_000) { (it % 251).toByte() }
        // A stream that hands back at most five bytes per read.
        val stingy = object : FilterInputStream(ByteArrayInputStream(data)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                super.read(buffer, offset, minOf(length, 5))
        }
        val encoded = ShareBase64.encode(stingy, data.size.toLong(), 12) { bytes, length ->
            Base64.getEncoder().encodeToString(bytes.copyOf(length))
        }
        assertEquals(Base64.getEncoder().encodeToString(data), encoded)
    }

    @Test
    fun wrongExpectedSizeStillEncodesWhole() {
        val data = ByteArray(100) { it.toByte() }
        val whole = Base64.getEncoder().encodeToString(data)
        assertEquals(whole, encode(data, expected = 0L))
        assertEquals(whole, encode(data, expected = 10L))
        assertEquals(whole, encode(data, expected = 10_000L))
    }

    @Test
    fun chunkNotMultipleOfThreeIsRefused() {
        for (chunk in intArrayOf(0, -3, 1, 2, 4, 100)) {
            try {
                encode(ByteArray(10), chunkBytes = chunk)
                fail("chunk $chunk should have been refused")
            } catch (expected: IllegalArgumentException) {
                // Refused before anything was read or encoded.
            }
        }
    }

    @Test
    fun defaultChunkIsMultipleOfThree() {
        assertEquals(0, ShareBase64.CHUNK_BYTES % 3)
        val data = ByteArray(ShareBase64.CHUNK_BYTES * 2 + 1) { (it % 251).toByte() }
        val encoded = ShareBase64.encode(
            ByteArrayInputStream(data),
            data.size.toLong(),
        ) { bytes, length -> Base64.getEncoder().encodeToString(bytes.copyOf(length)) }
        assertEquals(Base64.getEncoder().encodeToString(data), encoded)
    }
}
