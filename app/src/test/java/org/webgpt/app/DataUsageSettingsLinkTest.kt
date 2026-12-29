package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DataUsageSettingsLinkTest {

    @Test
    fun dataUsageScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.DATA_USAGE_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DataUsageSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DataUsageSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
