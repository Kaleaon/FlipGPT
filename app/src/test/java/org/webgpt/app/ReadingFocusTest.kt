package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingFocusTest {

    @Test
    fun audioManagerValuesArePinned() {
        // Copied from AudioManager; a wrong number here would
        // pause on a gain or resume into a call.
        assertEquals(1, ReadingFocus.AUDIOFOCUS_GAIN)
        assertEquals(-1, ReadingFocus.AUDIOFOCUS_LOSS)
        assertEquals(-2, ReadingFocus.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(-3, ReadingFocus.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0, ReadingFocus.REQUEST_FAILED)
        assertEquals(1, ReadingFocus.REQUEST_GRANTED)
        assertEquals(2, ReadingFocus.REQUEST_DELAYED)
    }

    @Test
    fun temporaryLossPausesAndGainResumes() {
        for (change in listOf(
            ReadingFocus.AUDIOFOCUS_LOSS_TRANSIENT,
            ReadingFocus.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
        )) {
            assertEquals(
                ReadingFocus.ChangeAction.PAUSE_FOR_NOW,
                ReadingFocus.changeAction(
                    change, speaking = true, pausedByFocus = false,
                ),
            )
        }
        assertEquals(
            ReadingFocus.ChangeAction.RESUME,
            ReadingFocus.changeAction(
                ReadingFocus.AUDIOFOCUS_GAIN,
                speaking = false, pausedByFocus = true,
            ),
        )
    }

    @Test
    fun permanentLossWaitsForManualResume() {
        assertEquals(
            ReadingFocus.ChangeAction.PAUSE_UNTIL_RESUMED,
            ReadingFocus.changeAction(
                ReadingFocus.AUDIOFOCUS_LOSS,
                speaking = true, pausedByFocus = false,
            ),
        )
        // No auto-resume is armed by a permanent loss, so a
        // later gain must not restart the reading.
        assertEquals(
            ReadingFocus.ChangeAction.NONE,
            ReadingFocus.changeAction(
                ReadingFocus.AUDIOFOCUS_GAIN,
                speaking = false, pausedByFocus = false,
            ),
        )
    }

    @Test
    fun idleAndUserPausedReadingsAreLeftAlone() {
        for (change in listOf(
            ReadingFocus.AUDIOFOCUS_LOSS,
            ReadingFocus.AUDIOFOCUS_LOSS_TRANSIENT,
            ReadingFocus.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
        )) {
            assertEquals(
                ReadingFocus.ChangeAction.NONE,
                ReadingFocus.changeAction(
                    change, speaking = false, pausedByFocus = false,
                ),
            )
        }
        // A gain while already speaking changes nothing, and an
        // unknown change never touches the reading.
        assertEquals(
            ReadingFocus.ChangeAction.NONE,
            ReadingFocus.changeAction(
                ReadingFocus.AUDIOFOCUS_GAIN,
                speaking = true, pausedByFocus = true,
            ),
        )
        assertEquals(
            ReadingFocus.ChangeAction.NONE,
            ReadingFocus.changeAction(
                99, speaking = true, pausedByFocus = false,
            ),
        )
    }

    @Test
    fun busyPhoneHoldsTheReadingInsteadOfTalkingOverIt() {
        assertEquals(
            ReadingFocus.StartAction.SPEAK,
            ReadingFocus.startAction(ReadingFocus.REQUEST_GRANTED),
        )
        assertEquals(
            ReadingFocus.StartAction.HOLD_PAUSED,
            ReadingFocus.startAction(ReadingFocus.REQUEST_FAILED),
        )
        assertEquals(
            ReadingFocus.StartAction.HOLD_PAUSED,
            ReadingFocus.startAction(ReadingFocus.REQUEST_DELAYED),
        )
        assertEquals(
            ReadingFocus.StartAction.SPEAK,
            ReadingFocus.startAction(99),
        )
    }
}
