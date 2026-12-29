package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncSettingsLinkTest {

    @Test
    fun syncScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.SYNC_SETTINGS",
                "android.settings.SETTINGS",
            ),
            SyncSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = SyncSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
