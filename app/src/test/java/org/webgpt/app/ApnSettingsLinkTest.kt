package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ApnSettingsLinkTest {

    @Test
    fun apnScreenIsTriedBeforeMobileNetworkAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.APN_SETTINGS",
                "android.settings.DATA_ROAMING_SETTINGS",
                "android.settings.SETTINGS",
            ),
            ApnSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = ApnSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
