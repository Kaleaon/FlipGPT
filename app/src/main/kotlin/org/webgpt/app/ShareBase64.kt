package org.webgpt.app

import java.io.InputStream

/**
 * Base64 for a shared file being dropped into the composer, encoded
 * as a stream. Kept pure (the platform encoder is injected) for JVM
 * tests.
 *
 * The inject cap is just under 50 MiB, so reading the whole cached
 * copy into a byte array and then encoding it held the raw file and
 * its roughly 67 MB of base64 text at the same time, on a
 * Go-edition phone. Encoding chunk by chunk keeps only the text
 * (which the drop sequence needs anyway) plus one small buffer.
 * Chunks are a multiple of three bytes, so no padding can appear
 * before the final chunk and the joined text is exactly what a
 * whole-file encode would produce.
 */
object ShareBase64 {

    /** 48 KiB: a multiple of three, small next to the payload. */
    const val CHUNK_BYTES = 3 * 16 * 1024

    /**
     * Encodes everything readable from [input]. [expectedBytes] only
     * sizes the result up front; a stream that yields more or fewer
     * bytes still encodes whole. [encodeChunk] must encode exactly
     * the first `length` bytes it is handed, without line wraps.
     */
    fun encode(
        input: InputStream,
        expectedBytes: Long,
        chunkBytes: Int = CHUNK_BYTES,
        encodeChunk: (ByteArray, Int) -> String,
    ): String {
        require(chunkBytes > 0 && chunkBytes % 3 == 0) {
            "chunk must be a positive multiple of three bytes"
        }
        val capacity = if (expectedBytes > 0) {
            minOf(((expectedBytes + 2) / 3) * 4, Int.MAX_VALUE.toLong()).toInt()
        } else {
            0
        }
        val out = StringBuilder(capacity)
        val buffer = ByteArray(chunkBytes)
        while (true) {
            var filled = 0
            while (filled < chunkBytes) {
                val read = input.read(buffer, filled, chunkBytes - filled)
                if (read < 0) break
                filled += read
            }
            if (filled == 0) break
            out.append(encodeChunk(buffer, filled))
            if (filled < chunkBytes) break
        }
        return out.toString()
    }
}
