package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickLaunchSettingsLinkTest {

    @Test
    fun quickLaunchIsTriedBeforeKeyboardAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.QUICK_LAUNCH_SETTINGS",
                "android.settings.INPUT_METHOD_SETTINGS",
                "android.settings.SETTINGS",
            ),
            QuickLaunchSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = QuickLaunchSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
