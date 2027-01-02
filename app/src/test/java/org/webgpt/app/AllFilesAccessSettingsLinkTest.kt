package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AllFilesAccessSettingsLinkTest {

    @Test
    fun perAppScreenIsTriedBeforeTheListAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION",
                "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION",
                "android.settings.SETTINGS",
            ),
            AllFilesAccessSettingsLink.actions(),
        )
    }

    @Test
    fun onlyThePerAppScreenNeedsPackageData() {
        assertTrue(
            AllFilesAccessSettingsLink.needsPackageData(
                "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION",
            ),
        )
        assertFalse(
            AllFilesAccessSettingsLink.needsPackageData(
                "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION",
            ),
        )
        assertFalse(
            AllFilesAccessSettingsLink.needsPackageData(
                "android.settings.SETTINGS",
            ),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = AllFilesAccessSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
