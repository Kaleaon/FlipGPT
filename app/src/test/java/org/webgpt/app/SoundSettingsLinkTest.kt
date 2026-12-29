package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SoundSettingsLinkTest {

    @Test
    fun soundScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.SOUND_SETTINGS",
                "android.settings.SETTINGS",
            ),
            SoundSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = SoundSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
