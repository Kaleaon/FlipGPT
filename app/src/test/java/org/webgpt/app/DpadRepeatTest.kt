package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DpadRepeatTest {

    @Test
    fun freshPressAlwaysRuns() {
        assertTrue(DpadRepeat.shouldRun(0, 1_000L, 999L, 240L))
        assertTrue(DpadRepeat.shouldRun(0, 1_000L, 0L, 240L))
    }

    @Test
    fun earlyRepeatsAreDroppedNotQueued() {
        // Android repeats roughly every 50 ms; scrolls pace at 240.
        assertFalse(DpadRepeat.shouldRun(1, 1_050L, 1_000L, 240L))
        assertFalse(DpadRepeat.shouldRun(4, 1_200L, 1_000L, 240L))
        assertFalse(DpadRepeat.shouldRun(5, 1_239L, 1_000L, 240L))
    }

    @Test
    fun repeatRunsOnceTheIntervalHasPassed() {
        assertTrue(DpadRepeat.shouldRun(5, 1_240L, 1_000L, 240L))
        assertTrue(DpadRepeat.shouldRun(9, 2_000L, 1_000L, 240L))
    }

    @Test
    fun steppingPacesFasterThanScrolling() {
        assertTrue(DpadRepeat.STEP_INTERVAL_MS < DpadRepeat.SCROLL_INTERVAL_MS)
        assertTrue(
            DpadRepeat.shouldRun(
                3, 1_150L, 1_000L, DpadRepeat.STEP_INTERVAL_MS
            )
        )
        assertFalse(
            DpadRepeat.shouldRun(
                3, 1_150L, 1_000L, DpadRepeat.SCROLL_INTERVAL_MS
            )
        )
    }

    @Test
    fun repeatWithNoRecordedLastRunStillActs() {
        assertTrue(DpadRepeat.shouldRun(2, 1_000L, 0L, 240L))
    }
}
