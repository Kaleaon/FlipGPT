package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AllAppsSettingsLinkTest {

    @Test
    fun allAppsAreTriedBeforeAppsAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS",
                "android.settings.APPLICATION_SETTINGS",
                "android.settings.SETTINGS",
            ),
            AllAppsSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = AllAppsSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
