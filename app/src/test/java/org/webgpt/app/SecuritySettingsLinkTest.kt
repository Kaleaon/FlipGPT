package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SecuritySettingsLinkTest {

    @Test
    fun securityScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.SECURITY_SETTINGS",
                "android.settings.SETTINGS",
            ),
            SecuritySettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = SecuritySettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
