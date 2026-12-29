package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchIconTest {

    @Test
    fun httpsIconAddressIsFetchable() {
        assertTrue(
            TouchIcon.isFetchableUrl(
                "https://chatgpt.com/apple-touch-icon.png",
            ),
        )
        assertTrue(
            TouchIcon.isFetchableUrl(
                "https://cdn.example.com:8443/icon-180.png?v=2",
            ),
        )
    }

    @Test
    fun nonHttpsAndCredentialAddressesAreRefused() {
        assertFalse(
            TouchIcon.isFetchableUrl(
                "http://chatgpt.com/apple-touch-icon.png",
            ),
        )
        assertFalse(TouchIcon.isFetchableUrl("data:image/png;base64,AAAA"))
        assertFalse(TouchIcon.isFetchableUrl("file:///sdcard/icon.png"))
        assertFalse(
            TouchIcon.isFetchableUrl(
                "https://user:pass@chatgpt.com/icon.png",
            ),
        )
        assertFalse(TouchIcon.isFetchableUrl(null))
        assertFalse(TouchIcon.isFetchableUrl(""))
        assertFalse(TouchIcon.isFetchableUrl("not a url"))
    }

    @Test
    fun overlongAddressIsRefused() {
        val long = "https://chatgpt.com/" + "a".repeat(2_048)
        assertFalse(TouchIcon.isFetchableUrl(long))
    }

    @Test
    fun sameAddressIsNotFetchedTwice() {
        val url = "https://chatgpt.com/apple-touch-icon.png"
        assertTrue(TouchIcon.shouldFetch(url, null, 32))
        assertFalse(TouchIcon.shouldFetch(url, url, 32))
        assertTrue(
            TouchIcon.shouldFetch(
                "https://chatgpt.com/icon-v2.png",
                url,
                32,
            ),
        )
    }

    @Test
    fun fullSizeIconAlreadyShowingSkipsTheFetch() {
        val url = "https://chatgpt.com/apple-touch-icon.png"
        assertTrue(TouchIcon.shouldFetch(url, null, 0))
        assertTrue(TouchIcon.shouldFetch(url, null, 191))
        assertFalse(TouchIcon.shouldFetch(url, null, 192))
        assertFalse(TouchIcon.shouldFetch(url, null, 512))
    }

    @Test
    fun onlyALargerUsableIconImproves() {
        assertTrue(TouchIcon.isImprovement(180, 180, 32))
        assertTrue(TouchIcon.isImprovement(180, 180, 0))
        assertFalse(TouchIcon.isImprovement(32, 32, 32))
        assertFalse(TouchIcon.isImprovement(16, 16, 32))
        // Specks and huge images are refused however large
        // the current icon is not.
        assertFalse(TouchIcon.isImprovement(8, 8, 0))
        assertFalse(TouchIcon.isImprovement(2048, 2048, 0))
    }

    @Test
    fun hostsCompareCaseInsensitively() {
        assertTrue(TouchIcon.sameHost("ChatGPT.com", "chatgpt.com"))
        assertTrue(TouchIcon.sameHost("chatgpt.com.", "chatgpt.com"))
        assertTrue(TouchIcon.sameHost(null, ""))
        assertFalse(TouchIcon.sameHost("chatgpt.com", "auth.openai.com"))
        assertFalse(TouchIcon.sameHost("chatgpt.com", null))
    }
}
