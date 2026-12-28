package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageTextTest {

    @Test
    fun blankPageCopyLeavesTheClipboardAlone() {
        assertEquals(PageText.Copy.EMPTY, PageText.copyAction(null))
        assertEquals(PageText.Copy.EMPTY, PageText.copyAction(""))
        assertEquals(PageText.Copy.EMPTY, PageText.copyAction("  \n "))
    }

    @Test
    fun ordinaryPageCopyCopies() {
        assertEquals(PageText.Copy.COPY, PageText.copyAction("hello"))
        assertEquals(
            PageText.Copy.COPY,
            PageText.copyAction("x".repeat(PasteText.MAX_CHARS)),
        )
    }

    @Test
    fun pageCopyPastTheCapIsRefusedWhole() {
        assertEquals(
            PageText.Copy.TOO_LARGE,
            PageText.copyAction("x".repeat(PasteText.MAX_CHARS + 1)),
        )
    }

    @Test
    fun emptyShareStaysEmpty() {
        assertEquals(PageText.Share.EMPTY, PageText.shareAction(null, null))
        assertEquals(PageText.Share.EMPTY, PageText.shareAction("", ""))
        assertEquals(0L, PageText.shareChars(null, ""))
    }

    @Test
    fun shareCountsTheJoiningNewline() {
        assertEquals(5L, PageText.shareChars("ab", "cd"))
        assertEquals(2L, PageText.shareChars("ab", null))
        // Text at the cap plus any address tips the message past it.
        assertEquals(
            PageText.Share.TOO_LARGE,
            PageText.shareAction("x".repeat(PasteText.MAX_CHARS), "https://example.com"),
        )
        assertEquals(
            PageText.Share.SHARE,
            PageText.shareAction("x".repeat(PasteText.MAX_CHARS - 2), "u"),
        )
    }

    @Test
    fun sharePastTheCapIsRefusedWhole() {
        assertEquals(
            PageText.Share.TOO_LARGE,
            PageText.shareAction("x".repeat(PasteText.MAX_CHARS + 1), null),
        )
        assertEquals(
            PageText.Share.TOO_LARGE,
            PageText.shareAction(null, "x".repeat(PasteText.MAX_CHARS + 1)),
        )
    }

    @Test
    fun overlongShareTitleIsDroppedNotTheFile() {
        assertNull(PageText.shareTitle(null))
        assertNull(PageText.shareTitle(""))
        assertEquals("caption", PageText.shareTitle("caption"))
        assertNull(PageText.shareTitle("x".repeat(PasteText.MAX_CHARS + 1)))
    }
}
