package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MobileNetworkSettingsLinkTest {

    @Test
    fun mobileScreenIsTriedBeforeWiderSettings() {
        assertEquals(
            listOf(
                "android.settings.DATA_ROAMING_SETTINGS",
                "android.settings.WIRELESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            MobileNetworkSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = MobileNetworkSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
