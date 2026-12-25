package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CopiedAddressTest {

    @Test
    fun plainCopiedAddressOpens() {
        assertEquals(
            "https://chatgpt.com/c/abc123",
            CopiedAddress.extract("https://chatgpt.com/c/abc123"),
        )
    }

    @Test
    fun addressInsideAMessageIsFound() {
        assertEquals(
            "https://chatgpt.com/c/abc123",
            CopiedAddress.extract(
                "look at this chat https://chatgpt.com/c/abc123 when you can",
            ),
        )
        assertEquals(
            "https://chatgpt.com/c/abc123",
            CopiedAddress.extract("[our chat](https://chatgpt.com/c/abc123)"),
        )
        assertEquals(
            "https://chatgpt.com/c/abc123",
            CopiedAddress.extract("try (https://chatgpt.com/c/abc123)."),
        )
    }

    @Test
    fun bareSiteAddressIsReadAsHttps() {
        assertEquals(
            "https://chatgpt.com/c/abc123",
            CopiedAddress.extract("chatgpt.com/c/abc123"),
        )
        assertEquals(
            "https://www.chatgpt.com/c/abc123",
            CopiedAddress.extract("go to www.chatgpt.com/c/abc123 please"),
        )
    }

    @Test
    fun signInAndForeignAddressesAreNeverOpened() {
        assertNull(
            CopiedAddress.extract(
                "https://chatgpt.com/auth/login?next=%2Fc%2Fabc123",
            ),
        )
        assertNull(CopiedAddress.extract("https://example.com/c/abc123"))
        assertNull(CopiedAddress.extract("https://evilchatgpt.com/c/abc"))
        assertNull(CopiedAddress.extract("evilchatgpt.com/c/abc"))
        assertNull(CopiedAddress.extract("http://chatgpt.com/c/abc"))
        assertNull(
            CopiedAddress.extract("https://chatgpt.com@evil.example/c/abc"),
        )
    }

    @Test
    fun firstUsableAddressWins() {
        assertEquals(
            "https://chatgpt.com/c/good",
            CopiedAddress.extract(
                "https://example.com/no then https://chatgpt.com/c/good",
            ),
        )
    }

    @Test
    fun noAddressNoOpen() {
        assertNull(CopiedAddress.extract(null))
        assertNull(CopiedAddress.extract(""))
        assertNull(CopiedAddress.extract("just some copied words"))
        assertNull(CopiedAddress.extract("x".repeat(100_001)))
    }
}
