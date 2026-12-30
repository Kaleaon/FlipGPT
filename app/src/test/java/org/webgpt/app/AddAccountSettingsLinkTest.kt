package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AddAccountSettingsLinkTest {

    @Test
    fun addAccountIsTriedBeforeSyncAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.ADD_ACCOUNT_SETTINGS",
                "android.settings.SYNC_SETTINGS",
                "android.settings.SETTINGS",
            ),
            AddAccountSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = AddAccountSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
