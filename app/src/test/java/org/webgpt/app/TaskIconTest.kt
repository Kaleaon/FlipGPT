package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskIconTest {

    @Test
    fun ordinaryFaviconsAreUsable() {
        assertTrue(TaskIcon.isUsable(16, 16))
        assertTrue(TaskIcon.isUsable(32, 32))
        assertTrue(TaskIcon.isUsable(192, 192))
        assertTrue(TaskIcon.isUsable(1024, 512))
    }

    @Test
    fun specksAndHugeImagesAreRefused() {
        assertFalse(TaskIcon.isUsable(0, 0))
        assertFalse(TaskIcon.isUsable(15, 64))
        assertFalse(TaskIcon.isUsable(64, 1))
        assertFalse(TaskIcon.isUsable(1025, 64))
        assertFalse(TaskIcon.isUsable(64, 4096))
    }

    @Test
    fun iconThatFitsIsNotScaled() {
        assertEquals(32 to 32, TaskIcon.scaledSize(32, 32))
        assertEquals(192 to 96, TaskIcon.scaledSize(192, 96))
    }

    @Test
    fun largeIconScalesDownKeepingAspect() {
        assertEquals(192 to 192, TaskIcon.scaledSize(1024, 1024))
        assertEquals(192 to 96, TaskIcon.scaledSize(512, 256))
        assertEquals(96 to 192, TaskIcon.scaledSize(256, 512))
    }

    @Test
    fun thinIconNeverRoundsAway() {
        val (w, h) = TaskIcon.scaledSize(1024, 16)
        assertEquals(192, w)
        assertTrue(h >= 1)
    }

    @Test
    fun firstIconReplacesAndSameHostRepeatsKeep() {
        val tracker = TaskIcon.Tracker()
        assertEquals(
            TaskIcon.Decision.REPLACE,
            tracker.decide("chatgpt.com", 32, 32),
        )
        assertEquals(
            TaskIcon.Decision.KEEP,
            tracker.decide("ChatGPT.com", 64, 64),
        )
    }

    @Test
    fun newHostIconReplaces() {
        val tracker = TaskIcon.Tracker()
        tracker.decide("chatgpt.com", 32, 32)
        assertEquals(
            TaskIcon.Decision.REPLACE,
            tracker.decide("auth.openai.com", 32, 32),
        )
    }

    @Test
    fun unusableIconFromNewHostClearsTheOldSites() {
        val tracker = TaskIcon.Tracker()
        tracker.decide("chatgpt.com", 32, 32)
        assertEquals(
            TaskIcon.Decision.CLEAR,
            tracker.decide("example.com", 8, 8),
        )
        // Cleared already: nothing left to clear twice.
        assertEquals(
            TaskIcon.Decision.KEEP,
            tracker.decide("example.com", 8, 8),
        )
    }

    @Test
    fun unusableIconFromSameHostKeepsTheGoodOne() {
        val tracker = TaskIcon.Tracker()
        tracker.decide("chatgpt.com", 32, 32)
        assertEquals(
            TaskIcon.Decision.KEEP,
            tracker.decide("chatgpt.com", 8, 8),
        )
    }

    @Test
    fun notedTouchIconIsNotDowngradedByTheFavicon() {
        val tracker = TaskIcon.Tracker()
        // Touch icon fetched and shown before any favicon.
        tracker.noteReplaced("chatgpt.com")
        assertEquals(
            TaskIcon.Decision.KEEP,
            tracker.decide("ChatGPT.com", 32, 32),
        )
        // A different host's icon still replaces it.
        assertEquals(
            TaskIcon.Decision.REPLACE,
            tracker.decide("auth.openai.com", 32, 32),
        )
    }

    @Test
    fun unnamedHostSharesOneBucket() {
        val tracker = TaskIcon.Tracker()
        assertEquals(
            TaskIcon.Decision.REPLACE,
            tracker.decide(null, 32, 32),
        )
        assertEquals(
            TaskIcon.Decision.KEEP,
            tracker.decide("", 32, 32),
        )
        assertEquals(
            TaskIcon.Decision.CLEAR,
            tracker.decide("chatgpt.com", 8, 8),
        )
    }
}
