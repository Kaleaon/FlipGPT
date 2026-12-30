package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationListenerSettingsLinkTest {

    @Test
    fun notificationAccessIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS",
                "android.settings.SETTINGS",
            ),
            NotificationListenerSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = NotificationListenerSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
