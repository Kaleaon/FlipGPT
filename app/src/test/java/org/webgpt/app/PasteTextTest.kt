package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PasteTextTest {

    @Test
    fun emptyClipboardNeverPastes() {
        assertEquals(PasteText.Action.EMPTY, PasteText.action(null))
        assertEquals(PasteText.Action.EMPTY, PasteText.action(""))
        assertEquals(PasteText.Action.EMPTY, PasteText.action("  \n "))
    }

    @Test
    fun shortTextPastesStraightAway() {
        assertEquals(PasteText.Action.PASTE, PasteText.action("hello"))
        assertEquals(
            PasteText.Action.PASTE,
            PasteText.action("x".repeat(PasteText.CONFIRM_ABOVE_CHARS)),
        )
    }

    @Test
    fun longTextAsksFirst() {
        assertEquals(
            PasteText.Action.CONFIRM,
            PasteText.action("x".repeat(PasteText.CONFIRM_ABOVE_CHARS + 1)),
        )
        assertEquals(
            PasteText.Action.CONFIRM,
            PasteText.action("x".repeat(PasteText.MAX_CHARS)),
        )
    }

    @Test
    fun hugeTextIsRefusedWhole() {
        assertEquals(
            PasteText.Action.TOO_LARGE,
            PasteText.action("x".repeat(PasteText.MAX_CHARS + 1)),
        )
    }
}
