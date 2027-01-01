package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationAssistantSettingsLinkTest {

    @Test
    fun notificationAssistantIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.NOTIFICATION_ASSISTANT_SETTINGS",
                "android.settings.SETTINGS",
            ),
            NotificationAssistantSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = NotificationAssistantSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
