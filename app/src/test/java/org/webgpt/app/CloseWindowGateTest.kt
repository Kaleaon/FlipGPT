package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseWindowGateTest {

    @Test
    fun firstAskIsAnnouncedRepeatsStayQuiet() {
        val gate = CloseWindowGate()
        assertTrue(gate.shouldTell("example.com", 1_000))
        assertFalse(gate.shouldTell("example.com", 2_000))
        // Hosts compare case-insensitively.
        assertFalse(gate.shouldTell("EXAMPLE.com", 3_000))
        assertFalse(
            gate.shouldTell(
                "example.com",
                1_000 + CloseWindowGate.COOLDOWN_MS - 1,
            ),
        )
    }

    @Test
    fun aDifferentHostIsADifferentFact() {
        val gate = CloseWindowGate()
        assertTrue(gate.shouldTell("example.com", 1_000))
        assertTrue(gate.shouldTell("other.example", 2_000))
    }

    @Test
    fun afterTheCooldownItMayBeSaidAgain() {
        val gate = CloseWindowGate()
        gate.shouldTell("example.com", 1_000)
        assertTrue(
            gate.shouldTell(
                "example.com",
                1_000 + CloseWindowGate.COOLDOWN_MS,
            ),
        )
    }

    @Test
    fun unnamedAsksShareOneBucket() {
        val gate = CloseWindowGate()
        assertTrue(gate.shouldTell(null, 1_000))
        assertFalse(gate.shouldTell(null, 2_000))
        assertFalse(gate.shouldTell("  ", 3_000))
    }

    @Test
    fun aBackwardsClockReadingDoesNotResetTheCooldown() {
        val gate = CloseWindowGate()
        gate.shouldTell("example.com", 100_000)
        assertFalse(gate.shouldTell("example.com", 1_000))
    }

    @Test
    fun rememberedHostsAreCappedOldestFirst() {
        val gate = CloseWindowGate(maxHosts = 2)
        gate.shouldTell("one.example", 1_000)
        gate.shouldTell("two.example", 2_000)
        gate.shouldTell("three.example", 3_000)
        // one.example was forgotten to stay under the cap, so its
        // next ask announces again instead of staying quiet.
        assertTrue(gate.shouldTell("one.example", 4_000))
        assertFalse(gate.shouldTell("three.example", 5_000))
    }
}
