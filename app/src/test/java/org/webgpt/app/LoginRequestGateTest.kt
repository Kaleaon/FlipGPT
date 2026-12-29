package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginRequestGateTest {

    @Test
    fun firstAskIsAnnouncedRepeatsStayQuiet() {
        val gate = LoginRequestGate()
        assertTrue(gate.shouldTell("example.com", "example", 1_000))
        assertFalse(gate.shouldTell("example.com", "example", 2_000))
        // Hosts and realms compare case-insensitively.
        assertFalse(gate.shouldTell("EXAMPLE.com", "Example", 3_000))
        assertFalse(
            gate.shouldTell(
                "example.com", "example",
                1_000 + LoginRequestGate.COOLDOWN_MS - 1,
            ),
        )
    }

    @Test
    fun differentHostOrRealmIsADifferentFact() {
        val gate = LoginRequestGate()
        assertTrue(gate.shouldTell("example.com", "example", 1_000))
        assertTrue(gate.shouldTell("other.example", "example", 2_000))
        assertTrue(gate.shouldTell("example.com", "other", 3_000))
    }

    @Test
    fun afterTheCooldownItMayBeSaidAgain() {
        val gate = LoginRequestGate()
        gate.shouldTell("example.com", "example", 1_000)
        assertTrue(
            gate.shouldTell(
                "example.com", "example",
                1_000 + LoginRequestGate.COOLDOWN_MS,
            ),
        )
    }

    @Test
    fun unnamedAsksShareOneBucket() {
        val gate = LoginRequestGate()
        assertTrue(gate.shouldTell(null, null, 1_000))
        assertFalse(gate.shouldTell(null, null, 2_000))
        assertFalse(gate.shouldTell("  ", "  ", 3_000))
    }

    @Test
    fun aBackwardsClockReadingDoesNotResetTheCooldown() {
        val gate = LoginRequestGate()
        gate.shouldTell("example.com", "example", 100_000)
        assertFalse(gate.shouldTell("example.com", "example", 1_000))
    }

    @Test
    fun anOversizedRealmIsBoundedBeforeItIsStored() {
        val gate = LoginRequestGate()
        val realm = "r".repeat(LoginRequestGate.MAX_REALM_CHARS + 50)
        assertTrue(gate.shouldTell("example.com", realm, 1_000))
        // Only the bounded prefix is the key, so a realm differing
        // past the bound is the same ask, not a fresh announcement.
        assertFalse(
            gate.shouldTell(
                "example.com",
                realm.dropLast(50) + "x".repeat(50),
                2_000,
            ),
        )
    }

    @Test
    fun rememberedPairsAreCappedOldestFirst() {
        val gate = LoginRequestGate(maxPairs = 2)
        gate.shouldTell("one.example", "r", 1_000)
        gate.shouldTell("two.example", "r", 2_000)
        gate.shouldTell("three.example", "r", 3_000)
        // one.example was forgotten to stay under the cap, so its
        // next ask announces again instead of staying quiet.
        assertTrue(gate.shouldTell("one.example", "r", 4_000))
        assertFalse(gate.shouldTell("three.example", "r", 5_000))
    }
}
