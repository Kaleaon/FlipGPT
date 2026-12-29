package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class BluetoothSettingsLinkTest {

    @Test
    fun bluetoothScreenIsTriedBeforeWiderSettings() {
        assertEquals(
            listOf(
                "android.settings.BLUETOOTH_SETTINGS",
                "android.settings.WIRELESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            BluetoothSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = BluetoothSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
