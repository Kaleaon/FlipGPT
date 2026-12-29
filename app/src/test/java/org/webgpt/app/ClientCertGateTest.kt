package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientCertGateTest {

    @Test
    fun firstAskFromAHostIsAnnounced() {
        assertTrue(ClientCertGate().shouldTell("example.com", 1_000))
    }

    @Test
    fun repeatsFromTheSameHostStayQuiet() {
        val gate = ClientCertGate()
        assertTrue(gate.shouldTell("example.com", 1_000))
        assertFalse(gate.shouldTell("example.com", 2_000))
        // Hostnames compare case-insensitively.
        assertFalse(gate.shouldTell("EXAMPLE.com", 3_000))
        assertFalse(
            gate.shouldTell("example.com", 1_000 + ClientCertGate.COOLDOWN_MS - 1),
        )
    }

    @Test
    fun aDifferentHostGetsItsOwnAnnouncement() {
        val gate = ClientCertGate()
        assertTrue(gate.shouldTell("one.example", 1_000))
        assertTrue(gate.shouldTell("two.example", 2_000))
        assertFalse(gate.shouldTell("one.example", 3_000))
    }

    @Test
    fun afterTheCooldownItMayBeSaidAgain() {
        val gate = ClientCertGate()
        assertTrue(gate.shouldTell("example.com", 1_000))
        assertTrue(
            gate.shouldTell("example.com", 1_000 + ClientCertGate.COOLDOWN_MS),
        )
        assertFalse(
            gate.shouldTell("example.com", 1_000 + ClientCertGate.COOLDOWN_MS + 1),
        )
    }

    @Test
    fun unnamedAsksShareOneBucket() {
        val gate = ClientCertGate()
        assertTrue(gate.shouldTell(null, 1_000))
        assertFalse(gate.shouldTell(null, 2_000))
        assertFalse(gate.shouldTell("  ", 3_000))
    }

    @Test
    fun aBackwardsClockReadingDoesNotResetTheCooldown() {
        val gate = ClientCertGate()
        assertTrue(gate.shouldTell("example.com", 100_000))
        assertFalse(gate.shouldTell("example.com", 1_000))
    }

    @Test
    fun rememberedHostsAreCappedOldestFirst() {
        val gate = ClientCertGate(maxHosts = 2)
        assertTrue(gate.shouldTell("one.example", 1_000))
        assertTrue(gate.shouldTell("two.example", 2_000))
        assertTrue(gate.shouldTell("three.example", 3_000))
        // one.example was forgotten to stay under the cap, so its
        // next ask announces again instead of staying quiet.
        assertTrue(gate.shouldTell("one.example", 4_000))
        assertFalse(gate.shouldTell("three.example", 5_000))
    }

    @Test
    fun displayHostCleansAndBoundsTheServerName() {
        assertEquals("example.com", ClientCertGate.displayHost(" example.com "))
        assertEquals(
            "example.com",
            ClientCertGate.displayHost("exa\u202Emple.com\u0007"),
        )
        assertNull(ClientCertGate.displayHost(null))
        assertNull(ClientCertGate.displayHost("  "))
        assertEquals(
            ClientCertGate.MAX_HOST_CHARS,
            ClientCertGate.displayHost("a".repeat(200))!!.length,
        )
    }
}
