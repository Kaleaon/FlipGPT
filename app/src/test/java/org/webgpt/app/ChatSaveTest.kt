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
    fun sectionFileIsNamedApartFromChatAndMessage() {
        assertEquals(
            "flipgpt-section-Getting started-20261227-063000.txt",
            ChatSave.sectionFileName("Getting started", "20261227-063000"),
        )
        assertEquals(
            "flipgpt-section-20261227-063000.txt",
            ChatSave.sectionFileName("ChatGPT", "20261227-063000"),
        )
        assertEquals(
            "flipgpt-section-20261227-063000.txt",
            ChatSave.sectionFileName(null, "20261227-063000"),
        )
    }

    @Test
    fun codeFileIsNamedApartFromChatMessageAndSection() {
        assertEquals(
            "flipgpt-code-Flip phone ideas-20261227-071000.txt",
            ChatSave.codeFileName("Flip phone: ideas?", "20261227-071000"),
        )
        assertEquals(
            "flipgpt-code-20261227-071000.txt",
            ChatSave.codeFileName("ChatGPT", "20261227-071000"),
        )
        assertEquals(
            "flipgpt-code-20261227-071000.txt",
            ChatSave.codeFileName(null, "20261227-071000"),
        )
    }

    @Test
    fun tableFileIsNamedApartFromChatMessageSectionAndCode() {
        assertEquals(
            "flipgpt-table-Flip phone ideas-20261227-075000.txt",
            ChatSave.tableFileName("Flip phone: ideas?", "20261227-075000"),
        )
        assertEquals(
            "flipgpt-table-20261227-075000.txt",
            ChatSave.tableFileName("ChatGPT", "20261227-075000"),
        )
        assertEquals(
            "flipgpt-table-20261227-075000.txt",
            ChatSave.tableFileName(null, "20261227-075000"),
        )
    }

    @Test
    fun listFileIsNamedApartFromChatMessageSectionCodeAndTable() {
        assertEquals(
            "flipgpt-list-Flip phone ideas-20261227-083000.txt",
            ChatSave.listFileName("Flip phone: ideas?", "20261227-083000"),
        )
        assertEquals(
            "flipgpt-list-20261227-083000.txt",
            ChatSave.listFileName("ChatGPT", "20261227-083000"),
        )
        assertEquals(
            "flipgpt-list-20261227-083000.txt",
            ChatSave.listFileName(null, "20261227-083000"),
        )
    }

    @Test
    fun quoteFileIsNamedApartFromChatMessageSectionCodeTableAndList() {
        assertEquals(
            "flipgpt-quote-Flip phone ideas-20261227-091000.txt",
            ChatSave.quoteFileName("Flip phone: ideas?", "20261227-091000"),
        )
        assertEquals(
            "flipgpt-quote-20261227-091000.txt",
            ChatSave.quoteFileName("ChatGPT", "20261227-091000"),
        )
        assertEquals(
            "flipgpt-quote-20261227-091000.txt",
            ChatSave.quoteFileName(null, "20261227-091000"),
        )
    }

    @Test
    fun paragraphFileIsNamedApartFromChatMessageSectionCodeTableListAndQuote() {
        assertEquals(
            "flipgpt-paragraph-Flip phone ideas-20261227-105000.txt",
            ChatSave.paragraphFileName("Flip phone: ideas?", "20261227-105000"),
        )
        assertEquals(
            "flipgpt-paragraph-20261227-105000.txt",
            ChatSave.paragraphFileName("ChatGPT", "20261227-105000"),
        )
        assertEquals(
            "flipgpt-paragraph-20261227-105000.txt",
            ChatSave.paragraphFileName(null, "20261227-105000"),
        )
    }

    @Test
    fun formulaFileIsNamedApartFromChatMessageSectionCodeTableListQuoteAndParagraph() {
        assertEquals(
            "flipgpt-formula-Flip phone ideas-20261227-121000.txt",
            ChatSave.formulaFileName("Flip phone: ideas?", "20261227-121000"),
        )
        assertEquals(
            "flipgpt-formula-20261227-121000.txt",
            ChatSave.formulaFileName("ChatGPT", "20261227-121000"),
        )
        assertEquals(
            "flipgpt-formula-20261227-121000.txt",
            ChatSave.formulaFileName(null, "20261227-121000"),
        )
    }

    @Test
    fun headingFileIsNamedApartFromChatMessageSectionCodeTableListQuoteParagraphAndFormula() {
        assertEquals(
            "flipgpt-heading-Getting started-20261227-141000.txt",
            ChatSave.headingFileName("Getting started", "20261227-141000"),
        )
        assertEquals(
            "flipgpt-heading-20261227-141000.txt",
            ChatSave.headingFileName("ChatGPT", "20261227-141000"),
        )
        assertEquals(
            "flipgpt-heading-20261227-141000.txt",
            ChatSave.headingFileName(null, "20261227-141000"),
        )
    }

    @Test
    fun linkFileIsNamedApartAndCarriesTheAddress() {
        assertEquals(
            "flipgpt-link-https example com some page-20261227-145000.txt",
            ChatSave.linkFileName(
                "https://example.com/some/page", "20261227-145000"
            ),
        )
        assertEquals(
            "flipgpt-link-20261227-145000.txt",
            ChatSave.linkFileName(null, "20261227-145000"),
        )
    }

    @Test
    fun draftFileIsNamedApartAndCarriesChatTitleNotDraft() {
        assertEquals(
            "flipgpt-draft-Flip phone ideas-20261227-171000.txt",
            ChatSave.draftFileName("Flip phone: ideas?", "20261227-171000"),
        )
        assertEquals(
            "flipgpt-draft-20261227-171000.txt",
            ChatSave.draftFileName("ChatGPT", "20261227-171000"),
        )
        assertEquals(
            "flipgpt-draft-20261227-171000.txt",
            ChatSave.draftFileName(null, "20261227-171000"),
        )
    }

    @Test
    fun addressFileIsNamedApartAndCarriesChatTitleNotAddress() {
        assertEquals(
            "flipgpt-address-Flip phone ideas-20261227-223000.txt",
            ChatSave.addressFileName("Flip phone: ideas?", "20261227-223000"),
        )
        assertEquals(
            "flipgpt-address-20261227-223000.txt",
            ChatSave.addressFileName("ChatGPT", "20261227-223000"),
        )
        assertEquals(
            "flipgpt-address-20261227-223000.txt",
            ChatSave.addressFileName(null, "20261227-223000"),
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
