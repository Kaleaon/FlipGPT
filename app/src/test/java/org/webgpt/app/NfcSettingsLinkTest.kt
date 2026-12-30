package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NfcSettingsLinkTest {

    @Test
    fun nfcIsTriedBeforeWirelessAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.NFC_SETTINGS",
                "android.settings.WIRELESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            NfcSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = NfcSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
