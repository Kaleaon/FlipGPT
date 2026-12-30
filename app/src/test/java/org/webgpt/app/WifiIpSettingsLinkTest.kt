package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class WifiIpSettingsLinkTest {

    @Test
    fun wifiIpIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.WIFI_IP_SETTINGS",
                "android.settings.SETTINGS",
            ),
            WifiIpSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = WifiIpSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
