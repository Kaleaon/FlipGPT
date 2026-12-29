package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsSettingsLinkTest {

    @Test
    fun ttsScreenIsTriedBeforeAccessibilityAndGeneralSettings() {
        assertEquals(
            listOf(
                "com.android.settings.TTS_SETTINGS",
                "android.settings.ACCESSIBILITY_SETTINGS",
                "android.settings.SETTINGS",
            ),
            TtsSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = TtsSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
