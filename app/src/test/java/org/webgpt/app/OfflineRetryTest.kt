package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineRetryTest {

    @Test
    fun retryReturnsToTheChatThatFailed() {
        assertEquals(
            "https://chatgpt.com/c/abc123",
            OfflineRetry.target(
                "https://chatgpt.com/c/abc123",
                "https://chatgpt.com/c/older",
            ),
        )
    }

    @Test
    fun signInFailureFallsBackToLastChatNotTheAuthAddress() {
        assertEquals(
            "https://chatgpt.com/c/older",
            OfflineRetry.target(
                "https://chatgpt.com/auth/login?next=%2Fc%2Fabc123",
                "https://chatgpt.com/c/older",
            ),
        )
        assertEquals(
            SiteConfig.HOME_URL,
            OfflineRetry.target("https://auth.openai.com/authorize?x=1", null),
        )
    }

    @Test
    fun foreignAndPlainHttpAddressesAreNeverRetried() {
        assertEquals(
            SiteConfig.HOME_URL,
            OfflineRetry.target("https://evilchatgpt.com/c/abc", null),
        )
        assertEquals(
            SiteConfig.HOME_URL,
            OfflineRetry.target("http://chatgpt.com/c/abc", null),
        )
        assertNull(OfflineRetry.usableChatUrl("https://chatgpt.com@evil.example/c/abc"))
        assertNull(OfflineRetry.usableChatUrl("https://chatgpt.com:8443/c/abc"))
    }

    @Test
    fun missingOrBrokenAddressesFallBackHome() {
        assertEquals(SiteConfig.HOME_URL, OfflineRetry.target(null, null))
        assertEquals(SiteConfig.HOME_URL, OfflineRetry.target("", "  "))
        assertEquals(SiteConfig.HOME_URL, OfflineRetry.target("not a url", "://broken"))
    }

    @Test
    fun siteSubdomainAndHomeItselfAreUsable() {
        assertEquals(
            "https://www.chatgpt.com/c/abc",
            OfflineRetry.target("https://www.chatgpt.com/c/abc", null),
        )
        assertEquals(
            SiteConfig.HOME_URL,
            OfflineRetry.target(SiteConfig.HOME_URL, "https://chatgpt.com/c/older"),
        )
    }
}
