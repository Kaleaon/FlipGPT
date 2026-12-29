package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageSettingsLinkTest {

    @Test
    fun languageScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.LOCALE_SETTINGS",
                "android.settings.SETTINGS",
            ),
            LanguageSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = LanguageSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
