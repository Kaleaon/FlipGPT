package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrintChatTest {

    @Test
    fun noTitleFallsBackToPlainName() {
        assertEquals("FlipGPT chat", PrintChat.jobName(null))
        assertEquals("FlipGPT chat", PrintChat.jobName("  "))
    }

    @Test
    fun genericPageTitleIsSkipped() {
        assertEquals("FlipGPT chat", PrintChat.jobName("ChatGPT"))
        assertEquals("FlipGPT chat", PrintChat.jobName("flipgpt"))
    }

    @Test
    fun chatTitleGoesInTheNameSanitized() {
        assertEquals(
            "FlipGPT - Flip phone ideas",
            PrintChat.jobName("Flip phone: ideas?"),
        )
        assertEquals("FlipGPT - a b c", PrintChat.jobName("a/b\\c"))
    }

    @Test
    fun longTitleIsCut() {
        val name = PrintChat.jobName("x".repeat(200))
        assertTrue(name.startsWith("FlipGPT - "))
        assertTrue(name.length <= "FlipGPT - ".length + PrintChat.MAX_TITLE_CHARS)
    }
}
