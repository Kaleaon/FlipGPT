package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessibilitySettingsLinkTest {

    @Test
    fun accessibilityScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.ACCESSIBILITY_SETTINGS",
                "android.settings.SETTINGS",
            ),
            AccessibilitySettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = AccessibilitySettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
