package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTrimTest {

    @Test
    fun mildRunningWarningKeepsTheCache() {
        assertFalse(MemoryTrim.shouldClearRamCache(MemoryTrim.RUNNING_MODERATE))
        assertFalse(MemoryTrim.shouldClearRamCache(0))
        assertFalse(MemoryTrim.shouldClearRamCache(-1))
    }

    @Test
    fun lowAndCriticalWhileRunningClearIt() {
        assertTrue(MemoryTrim.shouldClearRamCache(MemoryTrim.RUNNING_LOW))
        assertTrue(MemoryTrim.shouldClearRamCache(MemoryTrim.RUNNING_CRITICAL))
    }

    @Test
    fun hiddenAndBackgroundLevelsClearIt() {
        assertTrue(MemoryTrim.shouldClearRamCache(MemoryTrim.UI_HIDDEN))
        assertTrue(MemoryTrim.shouldClearRamCache(MemoryTrim.BACKGROUND))
        assertTrue(MemoryTrim.shouldClearRamCache(MemoryTrim.MODERATE))
        assertTrue(MemoryTrim.shouldClearRamCache(MemoryTrim.COMPLETE))
    }

    @Test
    fun aFutureLevelBeyondCompleteStillClearsIt() {
        assertTrue(MemoryTrim.shouldClearRamCache(MemoryTrim.COMPLETE + 1))
    }
}
