package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingLinkTest {

    @Test
    fun chatShareAndGptLinksLoadStripped() {
        assertEquals(
            "https://chatgpt.com/c/abc-123",
            IncomingLink.target(
                IncomingLink.ACTION_VIEW,
                "https://chatgpt.com/c/abc-123?utm=x#latest",
            ),
        )
        assertEquals(
            "https://chatgpt.com/share/abc-123",
            IncomingLink.target("https://chatgpt.com/share/abc-123/"),
        )
        assertEquals(
            "https://chatgpt.com/g/g-xyz",
            IncomingLink.target("https://chatgpt.com/g/g-xyz?model=gpt-5"),
        )
        assertEquals(
            "https://chatgpt.com/g/g-xyz/c/abc-123",
            IncomingLink.target("https://chatgpt.com/g/g-xyz/c/abc-123"),
        )
    }

    @Test
    fun homeKeepsItsQueryOnly() {
        assertEquals(
            SiteConfig.HOME_URL,
            IncomingLink.target("https://chatgpt.com"),
        )
        assertEquals(
            "https://chatgpt.com/?q=hello%20there",
            IncomingLink.target("https://chatgpt.com/?q=hello%20there#x"),
        )
        assertEquals(
            "https://chatgpt.com/?temporary-chat=true",
            IncomingLink.target(
                "HTTPS://CHATGPT.COM:443/?temporary-chat=true"
            ),
        )
    }

    @Test
    fun anythingElseLoadsNothing() {
        assertNull(
            IncomingLink.target(
                "android.intent.action.MAIN",
                "https://chatgpt.com/c/abc-123",
            )
        )
        assertNull(IncomingLink.target(null, "https://chatgpt.com/c/a"))
        assertNull(IncomingLink.target("https://chatgpt.com/auth/login"))
        assertNull(IncomingLink.target("https://chatgpt.com/settings"))
        assertNull(IncomingLink.target("https://chatgpt.com/c/"))
        assertNull(IncomingLink.target("https://chatgpt.com/c/a/b"))
        assertNull(IncomingLink.target("https://chatgpt.com/c/a%2Fb"))
        assertNull(IncomingLink.target("http://chatgpt.com/c/abc-123"))
        assertNull(IncomingLink.target("https://sub.chatgpt.com/c/a"))
        assertNull(IncomingLink.target("https://chatgpt.com.evil.example/c/a"))
        assertNull(
            IncomingLink.target("https://chatgpt.com@evil.example/c/a")
        )
        assertNull(IncomingLink.target("https://user@chatgpt.com/c/a"))
        assertNull(IncomingLink.target("https://chatgpt.com:8443/c/a"))
        assertNull(IncomingLink.target("https://chatgpt.com\\c\\a"))
        assertNull(IncomingLink.target(" https://chatgpt.com/c/a"))
        assertNull(IncomingLink.target("https://chatgpt.com/c/a b"))
        assertNull(IncomingLink.target(null))
        assertNull(IncomingLink.target(""))
        assertNull(
            IncomingLink.target(
                "https://chatgpt.com/?q=" + "a".repeat(2100)
            )
        )
    }
}
