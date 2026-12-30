package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceInputSettingsLinkTest {

    @Test
    fun voiceInputScreenIsTriedBeforeInputMethodAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.VOICE_INPUT_SETTINGS",
                "android.settings.INPUT_METHOD_SETTINGS",
                "android.settings.SETTINGS",
            ),
            VoiceInputSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = VoiceInputSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
