package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ZenModePrioritySettingsLinkTest {

    @Test
    fun priorityScreenIsTriedBeforeZenModeAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.ZEN_MODE_PRIORITY_SETTINGS",
                "android.settings.ZEN_MODE_SETTINGS",
                "android.settings.SETTINGS",
            ),
            ZenModePrioritySettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = ZenModePrioritySettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
