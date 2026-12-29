package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeBrowsingTest {

    @Test
    fun threatTypesAreGrouped() {
        // SAFE_BROWSING_THREAT_MALWARE, _UNWANTED_SOFTWARE, _PHISHING.
        assertEquals(SafeBrowsing.Kind.MALWARE, SafeBrowsing.kindFor(1))
        assertEquals(SafeBrowsing.Kind.UNWANTED, SafeBrowsing.kindFor(2))
        assertEquals(SafeBrowsing.Kind.PHISHING, SafeBrowsing.kindFor(3))
    }

    @Test
    fun unknownThreatsAreNotGuessedAt() {
        // SAFE_BROWSING_THREAT_UNKNOWN, _BILLING, and anything newer.
        assertEquals(SafeBrowsing.Kind.UNKNOWN, SafeBrowsing.kindFor(0))
        assertEquals(SafeBrowsing.Kind.UNKNOWN, SafeBrowsing.kindFor(4))
        assertEquals(SafeBrowsing.Kind.UNKNOWN, SafeBrowsing.kindFor(99))
        assertEquals(SafeBrowsing.Kind.UNKNOWN, SafeBrowsing.kindFor(-1))
    }

    @Test
    fun onlyThePageItselfIsExplained() {
        assertTrue(SafeBrowsing.shouldExplain(isForMainFrame = true))
        assertFalse(SafeBrowsing.shouldExplain(isForMainFrame = false))
    }

    @Test
    fun gateShowsOneDialogAtATime() {
        val gate = SafeBrowsing.Gate()
        assertTrue(gate.tryShow("bad.example", SafeBrowsing.Kind.PHISHING, 1_000L))
        assertFalse(gate.tryShow("other.example", SafeBrowsing.Kind.MALWARE, 2_000L))
        gate.dismissed()
        assertTrue(gate.tryShow("other.example", SafeBrowsing.Kind.MALWARE, 3_000L))
    }

    @Test
    fun gateHoldsRepeatsBackForTheCooldown() {
        val gate = SafeBrowsing.Gate()
        assertTrue(gate.tryShow("bad.example", SafeBrowsing.Kind.PHISHING, 1_000L))
        gate.dismissed()
        assertFalse(
            gate.tryShow(
                "bad.example", SafeBrowsing.Kind.PHISHING,
                1_000L + SafeBrowsing.COOLDOWN_MS - 1,
            ),
        )
        assertTrue(
            gate.tryShow(
                "bad.example", SafeBrowsing.Kind.PHISHING,
                1_000L + SafeBrowsing.COOLDOWN_MS,
            ),
        )
    }

    @Test
    fun gateCooldownIsPerHostAndKind() {
        val gate = SafeBrowsing.Gate()
        assertTrue(gate.tryShow("BAD.example", SafeBrowsing.Kind.PHISHING, 1_000L))
        gate.dismissed()
        // Same host in another case is the same hit; a different
        // kind or a different host is a new one worth explaining.
        assertFalse(gate.tryShow("bad.example", SafeBrowsing.Kind.PHISHING, 2_000L))
        assertTrue(gate.tryShow("bad.example", SafeBrowsing.Kind.MALWARE, 2_000L))
        gate.dismissed()
        assertTrue(gate.tryShow("worse.example", SafeBrowsing.Kind.PHISHING, 2_000L))
    }
}
