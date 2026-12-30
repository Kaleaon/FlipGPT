package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class WriteSettingsLinkTest {

    @Test
    fun writeSettingsIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.action.MANAGE_WRITE_SETTINGS",
                "android.settings.SETTINGS",
            ),
            WriteSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = WriteSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
