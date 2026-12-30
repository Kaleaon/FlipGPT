package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class HardKeyboardSettingsLinkTest {

    @Test
    fun physicalKeyboardIsTriedBeforeKeyboardAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.HARD_KEYBOARD_SETTINGS",
                "android.settings.INPUT_METHOD_SETTINGS",
                "android.settings.SETTINGS",
            ),
            HardKeyboardSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = HardKeyboardSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
