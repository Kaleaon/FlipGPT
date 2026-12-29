package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DateTimeSettingsLinkTest {

    @Test
    fun dateTimeScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.DATE_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DateTimeSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DateTimeSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
