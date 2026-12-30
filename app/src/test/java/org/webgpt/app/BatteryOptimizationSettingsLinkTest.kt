package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryOptimizationSettingsLinkTest {

    @Test
    fun batteryOptimizationScreenIsTriedBeforeBatterySaverAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS",
                "android.settings.BATTERY_SAVER_SETTINGS",
                "android.settings.SETTINGS",
            ),
            BatteryOptimizationSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = BatteryOptimizationSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
