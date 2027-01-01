package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLanguageSettingsLinkTest {

    @Test
    fun appLanguageIsTriedBeforePhoneLanguageAndGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.APP_LOCALE_SETTINGS",
                "android.settings.LOCALE_SETTINGS",
                "android.settings.SETTINGS",
            ),
            AppLanguageSettingsLink.actions(),
        )
    }

    @Test
    fun onlyThePerAppScreenNeedsPackageData() {
        assertTrue(
            AppLanguageSettingsLink.needsPackageData(
                "android.settings.APP_LOCALE_SETTINGS",
            ),
        )
        assertFalse(
            AppLanguageSettingsLink.needsPackageData(
                "android.settings.LOCALE_SETTINGS",
            ),
        )
        assertFalse(
            AppLanguageSettingsLink.needsPackageData(
                "android.settings.SETTINGS",
            ),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = AppLanguageSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
