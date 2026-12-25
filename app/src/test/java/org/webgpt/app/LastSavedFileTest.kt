package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LastSavedFileTest {

    @Test
    fun mediaStoreSaveRoundTrips() {
        val packed = LastSavedFile.pack(
            "flipgpt-chat-ideas-20261225-093000.txt",
            "text/plain",
            "content://media/external_primary/downloads/42",
        )
        val entry = LastSavedFile.unpack(packed)
        assertEquals("flipgpt-chat-ideas-20261225-093000.txt", entry?.name)
        assertEquals("text/plain", entry?.mime)
        assertTrue(entry?.isContentUri == true)
    }

    @Test
    fun legacyPathSaveRoundTrips() {
        val entry = LastSavedFile.unpack(
            LastSavedFile.pack(
                "image_123.png",
                "image/png",
                "/storage/emulated/0/Download/image_123.png",
            )
        )
        assertEquals("/storage/emulated/0/Download/image_123.png", entry?.location)
        assertTrue(entry?.isContentUri == false)
    }

    @Test
    fun webAndRelativeLocationsAreRefused() {
        assertNull(LastSavedFile.pack("x.txt", "text/plain", "https://example.com/x.txt"))
        assertNull(LastSavedFile.pack("x.txt", "text/plain", "Download/x.txt"))
        assertNull(LastSavedFile.pack("x.txt", "text/plain", "/storage/../etc/passwd"))
        assertNull(LastSavedFile.unpack("x.txt\ttext/plain\thttps://example.com/x.txt"))
    }

    @Test
    fun junkStoredValuesAreRefused() {
        assertNull(LastSavedFile.unpack(null))
        assertNull(LastSavedFile.unpack(""))
        assertNull(LastSavedFile.unpack("only-a-name"))
        assertNull(LastSavedFile.unpack("a\tb\tc\td"))
        assertNull(LastSavedFile.pack("  ", "text/plain", "content://media/1"))
    }

    @Test
    fun mimeIsCleanedOrDropped() {
        assertEquals("image/png", LastSavedFile.usableMime("image/png; charset=binary"))
        assertEquals("application/pdf", LastSavedFile.usableMime(" Application/PDF "))
        assertNull(LastSavedFile.usableMime("not a mime"))
        assertNull(LastSavedFile.usableMime(null))
        // A dropped type does not lose the file: the opener guesses.
        val entry = LastSavedFile.unpack(
            LastSavedFile.pack("report", "junk", "content://media/7")
        )
        assertEquals("", entry?.mime)
    }

    @Test
    fun nameCannotBreakThePacking() {
        val entry = LastSavedFile.unpack(
            LastSavedFile.pack("a\tb\nc.txt", "text/plain", "content://media/9")
        )
        assertEquals("a b c.txt", entry?.name)
    }
}
