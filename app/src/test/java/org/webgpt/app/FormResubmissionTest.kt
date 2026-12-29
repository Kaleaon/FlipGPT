package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormResubmissionTest {

    @Test
    fun firstAnswerWins() {
        val settlement = FormResubmission.Settlement()
        assertFalse(settlement.isSettled)
        assertEquals(
            FormResubmission.Choice.RESEND,
            settlement.settle(FormResubmission.Choice.RESEND),
        )
        assertTrue(settlement.isSettled)
        // A dismissal racing the button settles nothing more.
        assertNull(settlement.settle(FormResubmission.Choice.DONT_RESEND))
        assertNull(settlement.settle(FormResubmission.Choice.RESEND))
    }

    @Test
    fun backingOutCannotBeOverruled() {
        val settlement = FormResubmission.Settlement()
        assertEquals(
            FormResubmission.Choice.DONT_RESEND,
            settlement.settle(FormResubmission.Choice.DONT_RESEND),
        )
        assertNull(settlement.settle(FormResubmission.Choice.RESEND))
    }

    @Test
    fun gateShowsOneQuestionAtATime() {
        val gate = FormResubmission.Gate()
        assertTrue(gate.tryShow())
        assertFalse(gate.tryShow())
        gate.dismissed()
        assertTrue(gate.tryShow())
    }
}
