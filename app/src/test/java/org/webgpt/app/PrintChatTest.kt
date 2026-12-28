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
    fun messageNameNeverCarriesTheMessage() {
        assertEquals("FlipGPT message", PrintChat.messageJobName(null))
        assertEquals("FlipGPT message", PrintChat.messageJobName("ChatGPT"))
        assertEquals(
            "FlipGPT message - Flip phone ideas",
            PrintChat.messageJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun codeNameNeverCarriesTheCode() {
        assertEquals("FlipGPT code", PrintChat.codeJobName(null))
        assertEquals("FlipGPT code", PrintChat.codeJobName("ChatGPT"))
        assertEquals(
            "FlipGPT code - Flip phone ideas",
            PrintChat.codeJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun tableNameNeverCarriesTheTable() {
        assertEquals("FlipGPT table", PrintChat.tableJobName(null))
        assertEquals("FlipGPT table", PrintChat.tableJobName("ChatGPT"))
        assertEquals(
            "FlipGPT table - Flip phone ideas",
            PrintChat.tableJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun listNameNeverCarriesTheList() {
        assertEquals("FlipGPT list", PrintChat.listJobName(null))
        assertEquals("FlipGPT list", PrintChat.listJobName("ChatGPT"))
        assertEquals(
            "FlipGPT list - Flip phone ideas",
            PrintChat.listJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun quoteNameNeverCarriesTheQuote() {
        assertEquals("FlipGPT quote", PrintChat.quoteJobName(null))
        assertEquals("FlipGPT quote", PrintChat.quoteJobName("ChatGPT"))
        assertEquals(
            "FlipGPT quote - Flip phone ideas",
            PrintChat.quoteJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun paragraphNameNeverCarriesTheParagraph() {
        assertEquals("FlipGPT paragraph", PrintChat.paragraphJobName(null))
        assertEquals("FlipGPT paragraph", PrintChat.paragraphJobName("ChatGPT"))
        assertEquals(
            "FlipGPT paragraph - Flip phone ideas",
            PrintChat.paragraphJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun formulaNameNeverCarriesTheFormula() {
        assertEquals("FlipGPT formula", PrintChat.formulaJobName(null))
        assertEquals("FlipGPT formula", PrintChat.formulaJobName("ChatGPT"))
        assertEquals(
            "FlipGPT formula - Flip phone ideas",
            PrintChat.formulaJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun sectionNameNeverCarriesTheSection() {
        assertEquals("FlipGPT section", PrintChat.sectionJobName(null))
        assertEquals("FlipGPT section", PrintChat.sectionJobName("ChatGPT"))
        assertEquals(
            "FlipGPT section - Flip phone ideas",
            PrintChat.sectionJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun headingNameNeverCarriesTheHeading() {
        assertEquals("FlipGPT heading", PrintChat.headingJobName(null))
        assertEquals("FlipGPT heading", PrintChat.headingJobName("ChatGPT"))
        assertEquals(
            "FlipGPT heading - Flip phone ideas",
            PrintChat.headingJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun linkNameNeverCarriesTheAddress() {
        assertEquals("FlipGPT link", PrintChat.linkJobName(null))
        assertEquals("FlipGPT link", PrintChat.linkJobName("ChatGPT"))
        assertEquals(
            "FlipGPT link - Flip phone ideas",
            PrintChat.linkJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun addressNameNeverCarriesTheAddress() {
        assertEquals("FlipGPT address", PrintChat.addressJobName(null))
        assertEquals("FlipGPT address", PrintChat.addressJobName("ChatGPT"))
        assertEquals(
            "FlipGPT address - Flip phone ideas",
            PrintChat.addressJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun draftNameNeverCarriesTheDraft() {
        assertEquals("FlipGPT draft", PrintChat.draftJobName(null))
        assertEquals("FlipGPT draft", PrintChat.draftJobName("ChatGPT"))
        assertEquals(
            "FlipGPT draft - Flip phone ideas",
            PrintChat.draftJobName("Flip phone: ideas?"),
        )
    }

    @Test
    fun pageBreaksPackLinesAndKeepTallLines() {
        assertEquals(listOf(0), PrintChat.pageBreaks(emptyList(), 100))
        assertEquals(
            listOf(0, 2, 4),
            PrintChat.pageBreaks(listOf(40, 40, 40, 40, 40), 100),
        )
        assertEquals(
            listOf(0, 1, 2),
            PrintChat.pageBreaks(listOf(30, 250, 30), 100),
        )
        assertEquals(listOf(0), PrintChat.pageBreaks(listOf(10), 0))
    }

    @Test
    fun longTitleIsCut() {
        val name = PrintChat.jobName("x".repeat(200))
        assertTrue(name.startsWith("FlipGPT - "))
        assertTrue(name.length <= "FlipGPT - ".length + PrintChat.MAX_TITLE_CHARS)
    }
}
