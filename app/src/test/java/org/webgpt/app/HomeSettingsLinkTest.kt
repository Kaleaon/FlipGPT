package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSettingsLinkTest {

    @Test
    fun homeScreenIsTriedBeforeDefaultAppsAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.HOME_SETTINGS",
                "android.settings.MANAGE_DEFAULT_APPS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            HomeSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = HomeSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
