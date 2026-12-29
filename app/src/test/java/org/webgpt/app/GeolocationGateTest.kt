package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeolocationGateTest {

    @Test
    fun firstAskIsAnnounced() {
        assertTrue(GeolocationGate().shouldTell(1_000))
    }

    @Test
    fun repeatsInsideTheCooldownStayQuiet() {
        val gate = GeolocationGate()
        assertTrue(gate.shouldTell(1_000))
        // A page retrying, or another origin asking, seconds later:
        // the user has already been told location is not shared.
        assertFalse(gate.shouldTell(2_000))
        assertFalse(gate.shouldTell(1_000 + GeolocationGate.COOLDOWN_MS - 1))
    }

    @Test
    fun afterTheCooldownItMayBeSaidAgain() {
        val gate = GeolocationGate()
        assertTrue(gate.shouldTell(1_000))
        assertTrue(gate.shouldTell(1_000 + GeolocationGate.COOLDOWN_MS))
        // And that announcement starts a fresh cooldown.
        assertFalse(gate.shouldTell(1_000 + GeolocationGate.COOLDOWN_MS + 1))
    }

    @Test
    fun aBackwardsClockReadingDoesNotResetTheCooldown() {
        val gate = GeolocationGate()
        assertTrue(gate.shouldTell(100_000))
        assertFalse(gate.shouldTell(1_000))
    }
}
