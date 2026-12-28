package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the share-a-file rules: only base64 data URLs decode, the
 * size cap bites before decoding, and the cache name carries the
 * sweep prefix so shared files do not pile up on the phone.
 */
class ShareFileDataTest {

    @Test
    fun acceptsBase64DataUrls() {
        assertNull(ShareFileData.reject("data:image/png;base64,iVBORw0KGgo="))
        assertNull(ShareFileData.reject("DATA:IMAGE/PNG;BASE64,iVBORw0KGgo="))
        assertNull(ShareFileData.reject("data:text/plain;charset=utf-8;base64,aGk="))
        assertEquals("aGk=", ShareFileData.payload("data:text/plain;base64,aGk="))
    }

    @Test
    fun refusesAnythingTheDecoderCannotRead() {
        assertEquals(ShareFileData.Reject.NOT_A_DATA_URL, ShareFileData.reject(null))
        assertEquals(ShareFileData.Reject.NOT_A_DATA_URL, ShareFileData.reject("https://example.com/a.png"))
        assertEquals(ShareFileData.Reject.NOT_A_DATA_URL, ShareFileData.reject("data:image/png;base64"))
        // Percent-encoded text is a legal data URL, but not base64.
        assertEquals(ShareFileData.Reject.NOT_BASE64, ShareFileData.reject("data:text/plain,hello%20there"))
        assertEquals(ShareFileData.Reject.EMPTY, ShareFileData.reject("data:image/png;base64,"))
        assertEquals(ShareFileData.Reject.EMPTY, ShareFileData.reject("data:image/png;base64,  "))
        assertNull(ShareFileData.payload("data:text/plain,hello"))
    }

    @Test
    fun decodedSizeCountsPaddingAndSkipsWhitespace() {
        assertEquals(0L, ShareFileData.decodedSize(""))
        assertEquals(3L, ShareFileData.decodedSize("aGVsbG8".substring(0, 4)))
        assertEquals(2L, ShareFileData.decodedSize("aGk="))
        assertEquals(1L, ShareFileData.decodedSize("aA=="))
        assertEquals(5L, ShareFileData.decodedSize("aGVs\nbG8="))
    }

    @Test
    fun oversizedPayloadIsRefusedBeforeDecoding() {
        // Just over the cap once decoded: 4 chars carry 3 bytes.
        val chars = (ShareFileData.MAX_BYTES / 3 + 1) * 4
        val huge = "data:application/octet-stream;base64," + "A".repeat(chars.toInt())
        assertEquals(ShareFileData.Reject.TOO_LARGE, ShareFileData.reject(huge))
        assertNull(ShareFileData.payload(huge))
    }

    @Test
    fun saveCeilingReplacesTheShareCapButNotTheShapeRules() {
        // "hello" is 5 decoded bytes: over a 4-byte ceiling,
        // inside a 5-byte one, and shape-only checking passes it.
        val url = "data:text/plain;base64,aGVsbG8="
        assertEquals(ShareFileData.Reject.TOO_LARGE, ShareFileData.reject(url, 4L))
        assertNull(ShareFileData.reject(url, 5L))
        assertNull(ShareFileData.reject(url, Long.MAX_VALUE))
        // A blob export larger than the share cap still saves when
        // the free-space ceiling allows it.
        val chars = (ShareFileData.MAX_BYTES / 3 + 1) * 4
        val huge = "data:application/octet-stream;base64," + "A".repeat(chars.toInt())
        assertEquals(ShareFileData.Reject.TOO_LARGE, ShareFileData.reject(huge))
        assertNull(ShareFileData.reject(huge, Long.MAX_VALUE))
        // Shape rules bite under every ceiling.
        assertEquals(
            ShareFileData.Reject.NOT_BASE64,
            ShareFileData.reject("data:text/plain,hello%20there", Long.MAX_VALUE),
        )
        assertEquals(ShareFileData.Reject.EMPTY, ShareFileData.reject("data:text/plain;base64,", 5L))
        // Padding alone decodes to nothing, so it is empty too.
        assertEquals(ShareFileData.Reject.EMPTY, ShareFileData.reject("data:text/plain;base64,===="))
    }

    @Test
    fun cacheNameCarriesTheSweepPrefixAndStamp() {
        val name = ShareFileData.cacheName("photo.jpg", 123456789L)
        assertEquals("shared_file_123456789_photo.jpg", name)
        // The whole point: the cache sweep must recognise it.
        assertTrue(CacheFiles.shouldSweep(false, name, CacheFiles.MAX_AGE_MS + 1))
        // A repeat share under the same display name is a new file.
        assertTrue(ShareFileData.cacheName("photo.jpg", 1L) != ShareFileData.cacheName("photo.jpg", 2L))
    }

    @Test
    fun cacheNameCapsLengthKeepingTheExtension() {
        val name = ShareFileData.cacheName("a".repeat(250) + ".pdf", 42L)
        assertEquals(180, name.length)
        assertTrue(name.startsWith("shared_file_42_"))
        assertTrue(name.endsWith(".pdf"))
        val noExt = ShareFileData.cacheName("b".repeat(300), 42L)
        assertEquals(180, noExt.length)
    }

    @Test
    fun normalizeMimeKeepsRealTypesAndDropsTheRest() {
        val fallback = "application/octet-stream"
        assertEquals("image/png", ShareFileData.normalizeMime("image/png", fallback))
        assertEquals("image/svg+xml", ShareFileData.normalizeMime(" Image/SVG+XML ; charset=utf-8", fallback))
        assertEquals(fallback, ShareFileData.normalizeMime(null, fallback))
        assertEquals(fallback, ShareFileData.normalizeMime("image", fallback))
        assertEquals(fallback, ShareFileData.normalizeMime("image/png\nextra", fallback))
        assertEquals(fallback, ShareFileData.normalizeMime("/png", fallback))
        assertEquals(fallback, ShareFileData.normalizeMime("image/", fallback))
    }
}
