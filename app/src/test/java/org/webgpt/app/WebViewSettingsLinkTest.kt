package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class WebViewSettingsLinkTest {

    @Test
    fun webViewScreenIsTriedBeforeGeneralSettings() {
        assertEquals(
            listOf(
                "android.settings.WEBVIEW_SETTINGS",
                "android.settings.SETTINGS",
            ),
            WebViewSettingsLink.actions(),
        )
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = WebViewSettingsLink.actions()
        assertEquals(actions.size, actions.toSet().size)
    }
}
