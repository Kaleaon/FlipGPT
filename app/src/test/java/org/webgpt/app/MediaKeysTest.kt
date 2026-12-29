package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaKeysTest {

    @Test
    fun mediaKeyCodesArePinned() {
        // Copied from KeyEvent; a wrong number here would answer
        // some other key and ignore the headset button.
        assertEquals(79, MediaKeys.KEYCODE_HEADSETHOOK)
        assertEquals(85, MediaKeys.KEYCODE_MEDIA_PLAY_PAUSE)
        assertEquals(86, MediaKeys.KEYCODE_MEDIA_STOP)
        assertEquals(87, MediaKeys.KEYCODE_MEDIA_NEXT)
        assertEquals(88, MediaKeys.KEYCODE_MEDIA_PREVIOUS)
        assertEquals(126, MediaKeys.KEYCODE_MEDIA_PLAY)
        assertEquals(127, MediaKeys.KEYCODE_MEDIA_PAUSE)
        assertTrue(MediaKeys.isMediaKey(85))
        assertFalse(MediaKeys.isMediaKey(24)) // volume up stays volume
        assertFalse(MediaKeys.isMediaKey(66)) // enter is not media
    }

    @Test
    fun noReadingLeavesTheKeysAlone() {
        for (code in listOf(79, 85, 86, 87, 88, 126, 127)) {
            assertNull(MediaKeys.action(code, MediaKeys.State.IDLE))
        }
        assertNull(MediaKeys.action(66, MediaKeys.State.SPEAKING))
    }

    @Test
    fun playAndPauseAreOneWay() {
        assertEquals(
            MediaKeys.Action.PAUSE,
            MediaKeys.action(127, MediaKeys.State.SPEAKING),
        )
        assertEquals(
            MediaKeys.Action.PAUSE,
            MediaKeys.action(127, MediaKeys.State.PENDING),
        )
        assertEquals(
            MediaKeys.Action.NONE,
            MediaKeys.action(127, MediaKeys.State.PAUSED),
        )
        assertEquals(
            MediaKeys.Action.RESUME,
            MediaKeys.action(126, MediaKeys.State.PAUSED),
        )
        assertEquals(
            MediaKeys.Action.NONE,
            MediaKeys.action(126, MediaKeys.State.SPEAKING),
        )
        assertEquals(
            MediaKeys.Action.NONE,
            MediaKeys.action(126, MediaKeys.State.PENDING),
        )
    }

    @Test
    fun hookAndPlayPauseToggleInEveryState() {
        for (state in listOf(
            MediaKeys.State.SPEAKING,
            MediaKeys.State.PAUSED,
            MediaKeys.State.PENDING,
        )) {
            assertEquals(MediaKeys.Action.TOGGLE, MediaKeys.action(79, state))
            assertEquals(MediaKeys.Action.TOGGLE, MediaKeys.action(85, state))
            assertEquals(MediaKeys.Action.STOP, MediaKeys.action(86, state))
        }
    }

    @Test
    fun nextAndPreviousSkipExceptWhilePending() {
        assertEquals(
            MediaKeys.Action.SKIP_FORWARD,
            MediaKeys.action(87, MediaKeys.State.SPEAKING),
        )
        assertEquals(
            MediaKeys.Action.SKIP_BACK,
            MediaKeys.action(88, MediaKeys.State.PAUSED),
        )
        assertEquals(
            MediaKeys.Action.NONE,
            MediaKeys.action(87, MediaKeys.State.PENDING),
        )
        assertEquals(
            MediaKeys.Action.NONE,
            MediaKeys.action(88, MediaKeys.State.PENDING),
        )
    }
}
