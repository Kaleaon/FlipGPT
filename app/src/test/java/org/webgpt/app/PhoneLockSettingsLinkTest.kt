package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneLockSettingsLinkTest {

    @Test
    fun phoneLockIsTriedBeforeSecurityAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.app.action.SET_NEW_PASSWORD",
                "android.settings.SECURITY_SETTINGS",
                "android.settings.SETTINGS",
            ),
            PhoneLockSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = PhoneLockSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
