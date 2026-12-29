package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class StorageSettingsLinkTest {

    @Test
    fun storageScreensAreTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.INTERNAL_STORAGE_SETTINGS",
                "android.settings.MEMORY_CARD_SETTINGS",
                "android.settings.SETTINGS",
            ),
            StorageSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = StorageSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
