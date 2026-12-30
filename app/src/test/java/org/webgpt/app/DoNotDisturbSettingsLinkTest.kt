package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DoNotDisturbSettingsLinkTest {

    @Test
    fun doNotDisturbScreenIsTriedBeforeSoundAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS",
                "android.settings.SOUND_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DoNotDisturbSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DoNotDisturbSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
