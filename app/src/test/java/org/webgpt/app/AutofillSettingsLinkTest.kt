package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AutofillSettingsLinkTest {

    @Test
    fun autofillScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.AUTOFILL_SETTINGS",
                "android.settings.SETTINGS",
            ),
            AutofillSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = AutofillSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
