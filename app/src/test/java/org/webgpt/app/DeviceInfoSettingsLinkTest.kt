package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceInfoSettingsLinkTest {

    @Test
    fun aboutScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.DEVICE_INFO_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DeviceInfoSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DeviceInfoSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
