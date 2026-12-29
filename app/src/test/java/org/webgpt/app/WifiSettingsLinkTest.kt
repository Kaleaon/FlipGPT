package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class WifiSettingsLinkTest {

    @Test
    fun wifiScreenIsTriedBeforeWiderSettings() {
        assertEquals(
            listOf(
                "android.settings.WIFI_SETTINGS",
                "android.settings.WIRELESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            WifiSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = WifiSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
