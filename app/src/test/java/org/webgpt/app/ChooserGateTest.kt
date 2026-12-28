package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins the file-chooser gate: an idle chooser starts, a second
 * request beside a live picker is refused instead of hijacking it,
 * and only a request pending past the stale bound is replaced.
 */
class ChooserGateTest {

    @Test
    fun idleChooserStarts() {
        assertEquals(ChooserGate.Decision.START, ChooserGate.decide(null, 1_000L))
    }

    @Test
    fun secondRequestBesideLivePickerIsRefused() {
        assertEquals(
            ChooserGate.Decision.REFUSE_BUSY,
            ChooserGate.decide(busySinceMs = 1_000L, nowMs = 1_000L),
        )
        assertEquals(
            ChooserGate.Decision.REFUSE_BUSY,
            ChooserGate.decide(busySinceMs = 1_000L, nowMs = 1_000L + ChooserGate.STALE_MS - 1),
        )
    }

    @Test
    fun abandonedRequestIsReplacedAtTheStaleBound() {
        assertEquals(
            ChooserGate.Decision.REPLACE_STALE,
            ChooserGate.decide(busySinceMs = 1_000L, nowMs = 1_000L + ChooserGate.STALE_MS),
        )
        assertEquals(
            ChooserGate.Decision.REPLACE_STALE,
            ChooserGate.decide(busySinceMs = 1_000L, nowMs = 1_000L + ChooserGate.STALE_MS * 4),
        )
    }

    @Test
    fun clockGoingBackwardsStillRefuses() {
        // elapsedRealtime is monotonic, so this should not happen;
        // if it ever did, the live picker still wins.
        assertEquals(
            ChooserGate.Decision.REFUSE_BUSY,
            ChooserGate.decide(busySinceMs = 5_000L, nowMs = 1_000L),
        )
    }
}
