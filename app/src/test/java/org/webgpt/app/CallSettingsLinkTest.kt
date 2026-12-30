package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CallSettingsLinkTest {

    @Test
    fun callIsTriedBeforeNetworkAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.CALL_SETTINGS",
                "android.settings.WIRELESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            CallSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = CallSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
