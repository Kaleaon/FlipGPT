package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenByDefaultSettingsLinkTest {

    @Test
    fun openByDefaultIsTriedBeforeDefaultAppsAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.APP_OPEN_BY_DEFAULT_SETTINGS",
                "android.settings.MANAGE_DEFAULT_APP_SETTINGS",
                "android.settings.SETTINGS",
            ),
            OpenByDefaultSettingsLink.actions(),
        )
    }

    @Test
    fun onlyThePerAppScreenNeedsPackageData() {
        assertTrue(
            OpenByDefaultSettingsLink.needsPackageData(
                "android.settings.APP_OPEN_BY_DEFAULT_SETTINGS",
            ),
        )
        assertFalse(
            OpenByDefaultSettingsLink.needsPackageData(
                "android.settings.MANAGE_DEFAULT_APP_SETTINGS",
            ),
        )
        assertFalse(
            OpenByDefaultSettingsLink.needsPackageData(
                "android.settings.SETTINGS",
            ),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = OpenByDefaultSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
