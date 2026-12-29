package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AirplaneModeSettingsLinkTest {

    @Test
    fun airplaneModeScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.AIRPLANE_MODE_SETTINGS",
                "android.settings.SETTINGS",
            ),
            AirplaneModeSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = AirplaneModeSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
