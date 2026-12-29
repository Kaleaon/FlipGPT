package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HttpErrorGateTest {

    @Test
    fun mainFrameErrorsAreAnnouncedByKind() {
        val gate = HttpErrorGate()
        assertEquals(
            HttpErrorGate.Kind.NOT_FOUND,
            gate.shouldTell(404, true, "example.com", 1_000),
        )
        assertEquals(
            HttpErrorGate.Kind.REFUSED,
            gate.shouldTell(403, true, "example.com", 2_000),
        )
        assertEquals(
            HttpErrorGate.Kind.GONE,
            gate.shouldTell(410, true, "example.com", 3_000),
        )
        assertEquals(
            HttpErrorGate.Kind.TOO_MANY,
            gate.shouldTell(429, true, "example.com", 4_000),
        )
        assertEquals(
            HttpErrorGate.Kind.SERVER,
            gate.shouldTell(503, true, "example.com", 5_000),
        )
        assertEquals(
            HttpErrorGate.Kind.OTHER,
            gate.shouldTell(418, true, "example.com", 6_000),
        )
    }

    @Test
    fun subresourcesAndSuccessesStayQuiet() {
        val gate = HttpErrorGate()
        assertNull(gate.shouldTell(404, false, "example.com", 1_000))
        assertNull(gate.shouldTell(500, false, "example.com", 2_000))
        assertNull(gate.shouldTell(200, true, "example.com", 3_000))
        assertNull(gate.shouldTell(302, true, "example.com", 4_000))
    }

    @Test
    fun signInChallengesStayWithTheSignInDialog() {
        val gate = HttpErrorGate()
        assertNull(gate.shouldTell(401, true, "example.com", 1_000))
        assertNull(gate.shouldTell(407, true, "example.com", 2_000))
    }

    @Test
    fun repeatsForTheSameHostAndStatusStayQuiet() {
        val gate = HttpErrorGate()
        assertEquals(
            HttpErrorGate.Kind.NOT_FOUND,
            gate.shouldTell(404, true, "example.com", 1_000),
        )
        assertNull(gate.shouldTell(404, true, "example.com", 2_000))
        // Hostnames compare case-insensitively.
        assertNull(gate.shouldTell(404, true, "EXAMPLE.com", 3_000))
        assertNull(
            gate.shouldTell(
                404, true, "example.com",
                1_000 + HttpErrorGate.COOLDOWN_MS - 1,
            ),
        )
        // A different status from the same host is a different fact.
        assertEquals(
            HttpErrorGate.Kind.SERVER,
            gate.shouldTell(500, true, "example.com", 4_000),
        )
        // So is the same status from a different host.
        assertEquals(
            HttpErrorGate.Kind.NOT_FOUND,
            gate.shouldTell(404, true, "other.example", 5_000),
        )
    }

    @Test
    fun afterTheCooldownItMayBeSaidAgain() {
        val gate = HttpErrorGate()
        gate.shouldTell(404, true, "example.com", 1_000)
        assertEquals(
            HttpErrorGate.Kind.NOT_FOUND,
            gate.shouldTell(
                404, true, "example.com",
                1_000 + HttpErrorGate.COOLDOWN_MS,
            ),
        )
    }

    @Test
    fun unnamedErrorsShareOneBucketPerStatus() {
        val gate = HttpErrorGate()
        gate.shouldTell(404, true, null, 1_000)
        assertNull(gate.shouldTell(404, true, null, 2_000))
        assertNull(gate.shouldTell(404, true, "  ", 3_000))
        assertEquals(
            HttpErrorGate.Kind.SERVER,
            gate.shouldTell(500, true, null, 4_000),
        )
    }

    @Test
    fun aBackwardsClockReadingDoesNotResetTheCooldown() {
        val gate = HttpErrorGate()
        gate.shouldTell(404, true, "example.com", 100_000)
        assertNull(gate.shouldTell(404, true, "example.com", 1_000))
    }

    @Test
    fun rememberedPairsAreCappedOldestFirst() {
        val gate = HttpErrorGate(maxPairs = 2)
        gate.shouldTell(404, true, "one.example", 1_000)
        gate.shouldTell(404, true, "two.example", 2_000)
        gate.shouldTell(404, true, "three.example", 3_000)
        // one.example was forgotten to stay under the cap, so its
        // next error announces again instead of staying quiet.
        assertEquals(
            HttpErrorGate.Kind.NOT_FOUND,
            gate.shouldTell(404, true, "one.example", 4_000),
        )
        assertNull(gate.shouldTell(404, true, "three.example", 5_000))
    }
}
