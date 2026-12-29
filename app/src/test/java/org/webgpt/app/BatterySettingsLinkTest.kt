package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class BatterySettingsLinkTest {

    @Test
    fun batteryScreenIsTriedBeforeSaverAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.intent.action.POWER_USAGE_SUMMARY",
                "android.settings.BATTERY_SAVER_SETTINGS",
                "android.settings.SETTINGS",
            ),
            BatterySettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = BatterySettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
