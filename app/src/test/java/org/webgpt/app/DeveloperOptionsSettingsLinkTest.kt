package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DeveloperOptionsSettingsLinkTest {

    @Test
    fun developerOptionsAreTriedBeforeAboutPhoneAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
                "android.settings.DEVICE_INFO_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DeveloperOptionsSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DeveloperOptionsSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
