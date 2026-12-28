package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JsDialogTextTest {

    @Test
    fun shortMessagePassesThrough() {
        assertEquals("", JsDialogText.message(null))
        assertEquals("Delete this chat?", JsDialogText.message("Delete this chat?"))
        assertEquals("one\ntwo\tthree", JsDialogText.message("one\ntwo\tthree"))
    }

    @Test
    fun longMessageIsCappedWithEllipsis() {
        val capped = JsDialogText.message("a".repeat(100_000))
        assertEquals(JsDialogText.MAX_MESSAGE_CHARS + 1, capped.length)
        assertTrue(capped.endsWith("…"))
    }

    @Test
    fun capNeverSplitsASurrogatePair() {
        // The pair straddles the cap: the high half sits at the last
        // kept index, so the cut must move back before it.
        val text = "a".repeat(JsDialogText.MAX_MESSAGE_CHARS - 1) + "😀" + "b".repeat(50)
        val capped = JsDialogText.message(text)
        assertEquals("a".repeat(JsDialogText.MAX_MESSAGE_CHARS - 1) + "…", capped)
    }

    @Test
    fun controlAndDirectionOverridesAreStripped() {
        assertEquals(
            "ab",
            JsDialogText.message("a\u0000\u0007\u001B\u007Fb"),
        )
        assertEquals(
            "pay now",
            JsDialogText.message("pay\u202E now\u2066"),
        )
    }

    @Test
    fun promptDefaultIsCappedWithoutEllipsis() {
        assertEquals("", JsDialogText.promptDefault(null))
        assertEquals("name", JsDialogText.promptDefault("name"))
        val capped = JsDialogText.promptDefault("x".repeat(50_000))
        assertEquals(JsDialogText.MAX_DEFAULT_CHARS, capped.length)
        assertTrue(capped.all { it == 'x' })
    }

    @Test
    fun titleFallsBackAndIsCapped() {
        assertEquals("FlipGPT", JsDialogText.title(null, "FlipGPT"))
        assertEquals("FlipGPT", JsDialogText.title("  ", "FlipGPT"))
        assertEquals("chatgpt.com", JsDialogText.title("chatgpt.com", "FlipGPT"))
        val capped = JsDialogText.title("a".repeat(500) + ".example.com", "FlipGPT")
        assertEquals(JsDialogText.MAX_TITLE_CHARS + 1, capped.length)
        assertTrue(capped.endsWith("…"))
    }
}
