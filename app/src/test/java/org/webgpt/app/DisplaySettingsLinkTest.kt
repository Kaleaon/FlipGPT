package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplaySettingsLinkTest {

    @Test
    fun displayScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.DISPLAY_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DisplaySettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DisplaySettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
