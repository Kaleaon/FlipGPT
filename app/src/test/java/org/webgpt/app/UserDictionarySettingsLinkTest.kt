package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class UserDictionarySettingsLinkTest {

    @Test
    fun userDictionaryScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.USER_DICTIONARY_SETTINGS",
                "android.settings.SETTINGS",
            ),
            UserDictionarySettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = UserDictionarySettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
