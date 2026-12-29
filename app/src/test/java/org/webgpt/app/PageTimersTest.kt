package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTimersTest {

    @Test
    fun firstResumeAfterLaunchResumesNothing() {
        val timers = PageTimers()
        assertFalse(timers.resume())
    }

    @Test
    fun pauseFiresOnceUntilResumed() {
        val timers = PageTimers()
        assertTrue(timers.pause())
        assertFalse(timers.pause())
        assertFalse(timers.pause())
    }

    @Test
    fun resumeFiresOnceAfterAPause() {
        val timers = PageTimers()
        assertTrue(timers.pause())
        assertTrue(timers.resume())
        assertFalse(timers.resume())
    }

    @Test
    fun eachRoundTripPausesAndResumesAgain() {
        val timers = PageTimers()
        repeat(3) {
            assertTrue(timers.pause())
            assertTrue(timers.resume())
        }
    }
}
