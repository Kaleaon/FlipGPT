package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkOperatorSettingsLinkTest {

    @Test
    fun operatorIsTriedBeforeWirelessAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.NETWORK_OPERATOR_SETTINGS",
                "android.settings.WIRELESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            NetworkOperatorSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = NetworkOperatorSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
