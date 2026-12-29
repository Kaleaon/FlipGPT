package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class VpnSettingsLinkTest {

    @Test
    fun vpnScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.net.vpn.SETTINGS",
                "android.settings.SETTINGS",
            ),
            VpnSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = VpnSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
