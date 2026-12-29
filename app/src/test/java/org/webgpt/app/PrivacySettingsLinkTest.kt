package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PrivacySettingsLinkTest {

    @Test
    fun privacyScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.PRIVACY_SETTINGS",
                "android.settings.SETTINGS",
            ),
            PrivacySettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = PrivacySettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
