package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlaySettingsLinkTest {

    @Test
    fun drawOverAppsIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.action.MANAGE_OVERLAY_PERMISSION",
                "android.settings.SETTINGS",
            ),
            OverlaySettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = OverlaySettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
