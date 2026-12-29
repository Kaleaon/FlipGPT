package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptioningSettingsLinkTest {

    @Test
    fun captionScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.CAPTIONING_SETTINGS",
                "android.settings.SETTINGS",
            ),
            CaptioningSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = CaptioningSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
