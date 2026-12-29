package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardSettingsLinkTest {

    @Test
    fun keyboardScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.INPUT_METHOD_SETTINGS",
                "android.settings.SETTINGS",
            ),
            KeyboardSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = KeyboardSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
