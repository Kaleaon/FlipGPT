package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NightDisplaySettingsLinkTest {

    @Test
    fun nightDisplayIsTriedBeforeDisplayAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.NIGHT_DISPLAY_SETTINGS",
                "android.settings.DISPLAY_SETTINGS",
                "android.settings.SETTINGS",
            ),
            NightDisplaySettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = NightDisplaySettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
