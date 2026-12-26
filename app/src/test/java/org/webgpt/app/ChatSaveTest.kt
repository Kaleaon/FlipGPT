package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSaveTest {

    @Test
    fun noTitleFallsBackToStampOnly() {
        assertEquals(
            "flipgpt-chat-20261224-115000.txt",
            ChatSave.fileName(null, "20261224-115000"),
        )
        assertEquals(
            "flipgpt-chat-20261224-115000.txt",
            ChatSave.fileName("  ", "20261224-115000"),
        )
    }

    @Test
    fun genericPageTitleIsSkipped() {
        assertEquals(
            "flipgpt-chat-20261224-115000.txt",
            ChatSave.fileName("ChatGPT", "20261224-115000"),
        )
    }

    @Test
    fun chatTitleGoesInTheNameSanitized() {
        assertEquals(
            "flipgpt-chat-Flip phone ideas-20261224-115000.txt",
            ChatSave.fileName("Flip phone: ideas?", "20261224-115000"),
        )
        assertEquals(
            "flipgpt-chat-a b c-20261224-115000.txt",
            ChatSave.fileName("a/b\\c", "20261224-115000"),
        )
    }

    @Test
    fun messageFileIsNamedApartFromWholeChat() {
        assertEquals(
            "flipgpt-message-Flip phone ideas-20261224-115000.txt",
            ChatSave.messageFileName("Flip phone: ideas?", "20261224-115000"),
        )
        assertEquals(
            "flipgpt-message-20261224-115000.txt",
            ChatSave.messageFileName("ChatGPT", "20261224-115000"),
        )
        assertEquals(
            "flipgpt-message-20261224-115000.txt",
            ChatSave.messageFileName(null, "20261224-115000"),
        )
    }

    @Test
    fun longTitleIsCutButStampSurvives() {
        val name = ChatSave.fileName("x".repeat(200), "20261224-115000")
        assertTrue(name.endsWith("-20261224-115000.txt"))
        assertTrue(name.length <= "flipgpt-chat-".length + ChatSave.MAX_TITLE_CHARS +
            "-20261224-115000.txt".length)
    }
}
