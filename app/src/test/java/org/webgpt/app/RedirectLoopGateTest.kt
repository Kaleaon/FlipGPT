package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedirectLoopGateTest {

    @Test
    fun firstLoopFromAHostIsAnnounced() {
        assertTrue(RedirectLoopGate().shouldTell("example.com", 1_000))
    }

    @Test
    fun repeatsFromTheSameHostStayQuiet() {
        val gate = RedirectLoopGate()
        assertTrue(gate.shouldTell("example.com", 1_000))
        assertFalse(gate.shouldTell("example.com", 2_000))
        // Hostnames compare case-insensitively.
        assertFalse(gate.shouldTell("EXAMPLE.com", 3_000))
        assertFalse(
            gate.shouldTell("example.com", 1_000 + RedirectLoopGate.COOLDOWN_MS - 1),
        )
    }

    @Test
    fun aDifferentHostGetsItsOwnAnnouncement() {
        val gate = RedirectLoopGate()
        assertTrue(gate.shouldTell("one.example", 1_000))
        assertTrue(gate.shouldTell("two.example", 2_000))
        assertFalse(gate.shouldTell("one.example", 3_000))
    }

    @Test
    fun afterTheCooldownItMayBeSaidAgain() {
        val gate = RedirectLoopGate()
        assertTrue(gate.shouldTell("example.com", 1_000))
        assertTrue(
            gate.shouldTell("example.com", 1_000 + RedirectLoopGate.COOLDOWN_MS),
        )
        assertFalse(
            gate.shouldTell("example.com", 1_000 + RedirectLoopGate.COOLDOWN_MS + 1),
        )
    }

    @Test
    fun unnamedLoopsShareOneBucket() {
        val gate = RedirectLoopGate()
        assertTrue(gate.shouldTell(null, 1_000))
        assertFalse(gate.shouldTell(null, 2_000))
        assertFalse(gate.shouldTell("  ", 3_000))
    }

    @Test
    fun aBackwardsClockReadingDoesNotResetTheCooldown() {
        val gate = RedirectLoopGate()
        assertTrue(gate.shouldTell("example.com", 100_000))
        assertFalse(gate.shouldTell("example.com", 1_000))
    }

    @Test
    fun rememberedHostsAreCappedOldestFirst() {
        val gate = RedirectLoopGate(maxHosts = 2)
        assertTrue(gate.shouldTell("one.example", 1_000))
        assertTrue(gate.shouldTell("two.example", 2_000))
        assertTrue(gate.shouldTell("three.example", 3_000))
        // one.example was forgotten to stay under the cap, so its
        // next loop announces again instead of staying quiet.
        assertTrue(gate.shouldTell("one.example", 4_000))
        assertFalse(gate.shouldTell("three.example", 5_000))
    }

    @Test
    fun hostFromUrlNamesOnlyTheHost() {
        assertEquals(
            "chatgpt.com",
            RedirectLoopGate.hostFromUrl("https://chatgpt.com/c/abc?x=1#y"),
        )
        // Case, port and userinfo never reach the screen.
        assertEquals(
            "example.com",
            RedirectLoopGate.hostFromUrl("https://user:secret@EXAMPLE.com:8443/login"),
        )
        assertEquals(
            "2001:db8::1",
            RedirectLoopGate.hostFromUrl("http://[2001:db8::1]:8080/"),
        )
        assertEquals(
            "example.com",
            RedirectLoopGate.hostFromUrl("  https://example.com  "),
        )
    }

    @Test
    fun hostFromUrlRefusesMalformedAddresses() {
        assertNull(RedirectLoopGate.hostFromUrl(null))
        assertNull(RedirectLoopGate.hostFromUrl(""))
        assertNull(RedirectLoopGate.hostFromUrl("about:blank"))
        assertNull(RedirectLoopGate.hostFromUrl("https:///path"))
        assertNull(RedirectLoopGate.hostFromUrl("https://[]/"))
        assertNull(RedirectLoopGate.hostFromUrl("https://[::1/path"))
    }

    @Test
    fun hostFromUrlCleansAndBoundsTheName() {
        assertEquals(
            "example.com",
            RedirectLoopGate.hostFromUrl("https://exa\u202Emple.com\u0007/"),
        )
        assertEquals(
            RedirectLoopGate.MAX_HOST_CHARS,
            RedirectLoopGate.hostFromUrl("https://" + "a".repeat(200) + ".com/")!!.length,
        )
    }
}
