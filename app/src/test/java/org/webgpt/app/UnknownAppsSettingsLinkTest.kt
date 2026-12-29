package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class UnknownAppsSettingsLinkTest {

    @Test
    fun unknownAppsScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                "android.settings.SETTINGS",
            ),
            UnknownAppsSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = UnknownAppsSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
