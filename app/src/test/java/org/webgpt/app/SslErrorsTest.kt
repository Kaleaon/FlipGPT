package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SslErrorsTest {

    @Test
    fun dateCodesGroupTogether() {
        // SSL_NOTYETVALID, SSL_EXPIRED, SSL_DATE_INVALID.
        assertEquals(SslErrors.Kind.DATE, SslErrors.kindFor(0))
        assertEquals(SslErrors.Kind.DATE, SslErrors.kindFor(1))
        assertEquals(SslErrors.Kind.DATE, SslErrors.kindFor(4))
    }

    @Test
    fun mismatchAndUntrustedAreTheirOwnKinds() {
        assertEquals(SslErrors.Kind.NAME_MISMATCH, SslErrors.kindFor(2))
        assertEquals(SslErrors.Kind.UNTRUSTED, SslErrors.kindFor(3))
    }

    @Test
    fun unknownCodesAreInvalidNotGuessed() {
        assertEquals(SslErrors.Kind.INVALID, SslErrors.kindFor(5))
        assertEquals(SslErrors.Kind.INVALID, SslErrors.kindFor(-1))
        assertEquals(SslErrors.Kind.INVALID, SslErrors.kindFor(99))
    }

    @Test
    fun oneDialogAtATimeAndNoRepeatNagging() {
        val gate = SslErrors.Gate()
        assertTrue(gate.tryShow("chatgpt.com", SslErrors.Kind.DATE, 1_000))
        // A burst of subresource failures behind it stays quiet,
        // even for a different host.
        assertFalse(gate.tryShow("auth.openai.com", SslErrors.Kind.UNTRUSTED, 1_100))
        gate.dismissed()
        // Same host and kind inside the cooldown: still quiet.
        assertFalse(gate.tryShow("chatgpt.com", SslErrors.Kind.DATE, 30_000))
        // A different kind on the same host is new information.
        assertTrue(gate.tryShow("chatgpt.com", SslErrors.Kind.UNTRUSTED, 30_000))
        gate.dismissed()
        // After the cooldown the same failure may explain itself again.
        assertTrue(
            gate.tryShow(
                "chatgpt.com", SslErrors.Kind.UNTRUSTED,
                30_000 + SslErrors.COOLDOWN_MS,
            ),
        )
    }

    @Test
    fun retryForgetsTheCooldown() {
        val gate = SslErrors.Gate()
        assertTrue(gate.tryShow("chatgpt.com", SslErrors.Kind.DATE, 1_000))
        gate.retryChosen()
        // The retry failing the same way seconds later still explains.
        assertTrue(gate.tryShow("chatgpt.com", SslErrors.Kind.DATE, 3_000))
    }

    @Test
    fun hostCaseDoesNotDodgeTheCooldown() {
        val gate = SslErrors.Gate()
        assertTrue(gate.tryShow("ChatGPT.com", SslErrors.Kind.DATE, 1_000))
        gate.dismissed()
        assertFalse(gate.tryShow("chatgpt.com", SslErrors.Kind.DATE, 2_000))
    }
}
