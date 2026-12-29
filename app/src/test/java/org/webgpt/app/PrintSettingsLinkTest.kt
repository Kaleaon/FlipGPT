package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PrintSettingsLinkTest {

    @Test
    fun printingScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.ACTION_PRINT_SETTINGS",
                "android.settings.SETTINGS",
            ),
            PrintSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = PrintSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
