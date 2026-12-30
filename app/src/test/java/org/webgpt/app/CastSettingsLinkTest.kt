package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CastSettingsLinkTest {

    @Test
    fun castIsTriedBeforeWirelessAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.CAST_SETTINGS",
                "android.settings.WIRELESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            CastSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = CastSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
