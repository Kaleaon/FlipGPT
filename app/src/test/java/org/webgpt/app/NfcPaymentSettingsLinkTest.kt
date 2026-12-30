package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NfcPaymentSettingsLinkTest {

    @Test
    fun tapToPayIsTriedBeforeNfcAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.NFC_PAYMENT_SETTINGS",
                "android.settings.NFC_SETTINGS",
                "android.settings.SETTINGS",
            ),
            NfcPaymentSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = NfcPaymentSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
