package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageFocusGateTest {

    @Test
    fun theWindowOnScreenMayTakeFocus() {
        assertTrue(
            PageFocusGate.mayTakeFocus(
                isWindowOnScreen = true,
                isAttached = true,
                activityGone = false,
                fullscreenUp = false,
            ),
        )
    }

    @Test
    fun aCoveredWindowMayNotStealTheKeys() {
        // Main page behind a popup, or a popup under a newer one.
        assertFalse(
            PageFocusGate.mayTakeFocus(
                isWindowOnScreen = false,
                isAttached = true,
                activityGone = false,
                fullscreenUp = false,
            ),
        )
    }

    @Test
    fun aDetachedViewHasNothingToFocus() {
        assertFalse(
            PageFocusGate.mayTakeFocus(
                isWindowOnScreen = true,
                isAttached = false,
                activityGone = false,
                fullscreenUp = false,
            ),
        )
    }

    @Test
    fun aFinishingActivityAndFullscreenRefuse() {
        assertFalse(
            PageFocusGate.mayTakeFocus(
                isWindowOnScreen = true,
                isAttached = true,
                activityGone = true,
                fullscreenUp = false,
            ),
        )
        assertFalse(
            PageFocusGate.mayTakeFocus(
                isWindowOnScreen = true,
                isAttached = true,
                activityGone = false,
                fullscreenUp = true,
            ),
        )
    }
}
