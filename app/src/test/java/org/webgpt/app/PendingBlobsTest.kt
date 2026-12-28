package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the waiting-blob-downloads rule: each download waits under
 * its own id and is answered by that id however the reads finish,
 * the number waiting is capped, and a refused or duplicate id
 * leaves the waiting downloads untouched.
 */
class PendingBlobsTest {

    @Test
    fun repliesMatchTheirOwnDownloadOutOfOrder() {
        val pending = PendingBlobs<String>()
        assertTrue(pending.add(1, "first.png"))
        assertTrue(pending.add(2, "second.pdf"))
        assertEquals("second.pdf", pending.take(2))
        assertEquals("first.png", pending.take(1))
        assertEquals(0, pending.size)
    }

    @Test
    fun unknownOrAnsweredIdTakesNothing() {
        val pending = PendingBlobs<String>()
        pending.add(7, "a.txt")
        assertNull(pending.take(8))
        assertEquals("a.txt", pending.take(7))
        assertNull(pending.take(7))
    }

    @Test
    fun capRefusesNewOnesAndKeepsWaitingOnes() {
        val pending = PendingBlobs<String>(maxWaiting = 2)
        assertTrue(pending.add(1, "a"))
        assertTrue(pending.add(2, "b"))
        assertFalse(pending.add(3, "c"))
        assertEquals(2, pending.size)
        assertEquals("a", pending.take(1))
        assertTrue(pending.add(3, "c"))
    }

    @Test
    fun duplicateIdDoesNotReplaceTheWaitingDownload() {
        val pending = PendingBlobs<String>()
        assertTrue(pending.add(5, "original"))
        assertFalse(pending.add(5, "impostor"))
        assertEquals("original", pending.take(5))
    }

    @Test
    fun clearDropsEverything() {
        val pending = PendingBlobs<String>()
        pending.add(1, "a")
        pending.add(2, "b")
        pending.clear()
        assertEquals(0, pending.size)
        assertNull(pending.take(1))
    }
}
