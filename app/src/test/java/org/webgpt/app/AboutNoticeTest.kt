package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutNoticeTest {

    @Test
    fun dialogCreditsUpstreamLicenceAndUnofficialStatus() {
        val text = AboutNotice.dialogText()
        assertTrue(text.contains("fork of WebGPT by MrHuaweiFan"))
        assertTrue(text.contains("MIT licence"))
        assertTrue(text.contains("unofficial client"))
        assertTrue(text.contains("not made by, or affiliated with, OpenAI"))
    }

    @Test
    fun dialogNamesBothSourceAddresses() {
        val text = AboutNotice.dialogText()
        assertTrue(text.contains(AboutNotice.FLIPGPT_SOURCE))
        assertTrue(text.contains(AboutNotice.UPSTREAM_SOURCE))
    }

    @Test
    fun copyTextIsJustTheTwoLabelledLinks() {
        assertEquals(
            "FlipGPT source: https://github.com/Kaleaon/FlipGPT\n" +
                "WebGPT source: https://github.com/MrHuaweiFan/WebGPT",
            AboutNotice.copyText(),
        )
    }

    @Test
    fun sourceAddressesArePlainHttpsWithNoSpaces() {
        for (url in listOf(AboutNotice.FLIPGPT_SOURCE, AboutNotice.UPSTREAM_SOURCE)) {
            assertTrue(url.startsWith("https://github.com/"))
            assertFalse(url.contains(' '))
            assertFalse(url.contains('\n'))
        }
    }
}
