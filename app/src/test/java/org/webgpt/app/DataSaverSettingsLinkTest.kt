package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DataSaverSettingsLinkTest {

    @Test
    fun dataSaverIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.DATA_SAVER_SETTINGS",
                "android.settings.SETTINGS",
            ),
            DataSaverSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DataSaverSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
