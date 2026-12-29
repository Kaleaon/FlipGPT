package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenPrivacyTest {

    @Test
    fun turningOnSetsTheFlagOnce() {
        assertEquals(
            ScreenPrivacy.Action.SET,
            ScreenPrivacy.action(enabled = true, currentlySecure = false),
        )
        assertEquals(
            ScreenPrivacy.Action.NONE,
            ScreenPrivacy.action(enabled = true, currentlySecure = true),
        )
    }

    @Test
    fun turningOffClearsTheFlagOnce() {
        assertEquals(
            ScreenPrivacy.Action.CLEAR,
            ScreenPrivacy.action(enabled = false, currentlySecure = true),
        )
        assertEquals(
            ScreenPrivacy.Action.NONE,
            ScreenPrivacy.action(enabled = false, currentlySecure = false),
        )
    }

    @Test
    fun resumeSnapshotSkippedOnlyWhenPrivate() {
        assertFalse(ScreenPrivacy.shouldCaptureSnapshot(enabled = true))
        assertTrue(ScreenPrivacy.shouldCaptureSnapshot(enabled = false))
    }
}
