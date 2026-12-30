package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageAccessSettingsLinkTest {

    @Test
    fun usageAccessIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.USAGE_ACCESS_SETTINGS",
                "android.settings.SETTINGS",
            ),
            UsageAccessSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = UsageAccessSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
