package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LastChatTest {

    private val chat = "https://chatgpt.com/c/abc-123"
    private val other = "https://chatgpt.com/c/def-456"

    @Test
    fun onlyRealChatAddressesAreRememberedStripped() {
        assertEquals(chat, LastChat.remembered(chat))
        assertEquals(
            chat,
            LastChat.remembered("$chat?model=gpt-5#latest"),
        )
        assertEquals(
            "https://chatgpt.com/g/g-xyz/c/abc-123",
            LastChat.remembered("https://chatgpt.com/g/g-xyz/c/abc-123?x=1"),
        )
        assertNull(LastChat.remembered("https://chatgpt.com/"))
        assertNull(
            LastChat.remembered("https://chatgpt.com/?temporary-chat=true")
        )
        assertNull(LastChat.remembered("https://chatgpt.com/auth/login"))
        assertNull(LastChat.remembered("https://chatgpt.com/c/"))
        assertNull(LastChat.remembered("https://chatgpt.com/c/a/b"))
        assertNull(LastChat.remembered("https://example.com/c/abc-123"))
        assertNull(
            LastChat.remembered("https://sub.chatgpt.com/c/abc-123")
        )
        assertNull(LastChat.remembered("http://chatgpt.com/c/abc-123"))
        assertNull(LastChat.remembered(null))
    }

    @Test
    fun chatReplacesHomeClearsOtherPagesKeep() {
        assertEquals(other, LastChat.update(chat, other))
        assertNull(LastChat.update(chat, "https://chatgpt.com/"))
        assertNull(
            LastChat.update(
                chat, "https://chatgpt.com/?temporary-chat=true"
            )
        )
        assertEquals(
            chat,
            LastChat.update(chat, "https://chatgpt.com/auth/login"),
        )
        assertEquals(
            chat,
            LastChat.update(chat, "https://chatgpt.com/g/g-xyz"),
        )
        assertNull(LastChat.update("junk", "https://example.com/"))
    }

    @Test
    fun launchReopensUnlessOffOrSharing() {
        assertEquals(
            chat,
            LastChat.launchTarget(chat, reopenEnabled = true, shareIntent = false),
        )
        assertEquals(
            SiteConfig.HOME_URL,
            LastChat.launchTarget(chat, reopenEnabled = false, shareIntent = false),
        )
        assertEquals(
            SiteConfig.HOME_URL,
            LastChat.launchTarget(chat, reopenEnabled = true, shareIntent = true),
        )
        assertEquals(
            SiteConfig.HOME_URL,
            LastChat.launchTarget("junk", reopenEnabled = true, shareIntent = false),
        )
        assertEquals(
            SiteConfig.HOME_URL,
            LastChat.launchTarget(null, reopenEnabled = true, shareIntent = false),
        )
    }
}
