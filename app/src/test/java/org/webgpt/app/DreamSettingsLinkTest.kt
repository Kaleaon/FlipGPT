package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DreamSettingsLinkTest {

    @Test
    fun screensaverIsTriedBeforeDisplayAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.DREAM_SETTINGS",
                "android.settings.DISPLAY_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DreamSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DreamSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
