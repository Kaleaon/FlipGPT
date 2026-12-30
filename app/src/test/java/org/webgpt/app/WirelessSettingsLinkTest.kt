package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class WirelessSettingsLinkTest {

    @Test
    fun wirelessIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.WIRELESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            WirelessSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = WirelessSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
