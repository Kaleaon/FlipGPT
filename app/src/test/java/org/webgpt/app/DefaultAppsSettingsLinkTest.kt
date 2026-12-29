package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultAppsSettingsLinkTest {

    @Test
    fun defaultAppsScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.MANAGE_DEFAULT_APPS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DefaultAppsSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DefaultAppsSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
