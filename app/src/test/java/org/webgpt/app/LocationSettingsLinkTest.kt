package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LocationSettingsLinkTest {

    @Test
    fun locationScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.LOCATION_SOURCE_SETTINGS",
                "android.settings.SETTINGS",
            ),
            LocationSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = LocationSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
