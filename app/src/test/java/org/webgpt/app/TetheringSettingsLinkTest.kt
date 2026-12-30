package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class TetheringSettingsLinkTest {

    @Test
    fun tetheringIsTriedBeforeNetworkAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.TETHER_SETTINGS",
                "android.settings.WIRELESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            TetheringSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = TetheringSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
