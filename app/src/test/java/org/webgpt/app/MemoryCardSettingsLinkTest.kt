package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryCardSettingsLinkTest {

    @Test
    fun memoryCardIsTriedBeforeStorageAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.MEMORY_CARD_SETTINGS",
                "android.settings.INTERNAL_STORAGE_SETTINGS",
                "android.settings.SETTINGS",
            ),
            MemoryCardSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = MemoryCardSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
