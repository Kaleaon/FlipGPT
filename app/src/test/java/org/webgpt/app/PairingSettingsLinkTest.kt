package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PairingSettingsLinkTest {

    @Test
    fun pairingIsTriedBeforeBluetoothAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.PAIRING_SETTINGS",
                "android.settings.BLUETOOTH_SETTINGS",
                "android.settings.SETTINGS",
            ),
            PairingSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = PairingSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
