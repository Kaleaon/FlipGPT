package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchSettingsLinkTest {

    @Test
    fun searchIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.SEARCH_SETTINGS",
                "android.settings.SETTINGS",
            ),
            SearchSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = SearchSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
