package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSettingsLinkTest {

    @Test
    fun appNotificationScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.APP_NOTIFICATION_SETTINGS",
                "android.settings.SETTINGS",
            ),
            NotificationSettingsLink.actions(),
        )
    }

    @Test
    fun onlyTheAppScreenNeedsThePackageExtra() {
        assertEquals(
            "android.provider.extra.APP_PACKAGE",
            NotificationSettingsLink.EXTRA_APP_PACKAGE,
        )
        assertTrue(
            NotificationSettingsLink.needsPackage(
                "android.settings.APP_NOTIFICATION_SETTINGS",
            ),
        )
        assertFalse(
            NotificationSettingsLink.needsPackage(
                "android.settings.SETTINGS",
            ),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = NotificationSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
