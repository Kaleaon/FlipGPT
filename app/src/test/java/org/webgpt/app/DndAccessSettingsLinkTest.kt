package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DndAccessSettingsLinkTest {

    @Test
    fun dndAccessIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.ACTION_CONDITION_PROVIDER_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DndAccessSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DndAccessSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
