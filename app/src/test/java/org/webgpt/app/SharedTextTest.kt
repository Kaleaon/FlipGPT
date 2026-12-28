package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SharedTextTest {

    @Test
    fun blankShareNeverReplacesTheClipboard() {
        assertEquals(SharedText.Action.EMPTY, SharedText.action(null))
        assertEquals(SharedText.Action.EMPTY, SharedText.action(""))
        assertEquals(SharedText.Action.EMPTY, SharedText.action("  \n "))
    }

    @Test
    fun ordinaryShareCopies() {
        assertEquals(SharedText.Action.COPY, SharedText.action("hello"))
        // Exactly at the paste cap still pastes, so it still copies.
        assertEquals(
            SharedText.Action.COPY,
            SharedText.action("x".repeat(PasteText.MAX_CHARS)),
        )
    }

    @Test
    fun shareTooLongToPasteIsRefusedWhole() {
        assertEquals(
            SharedText.Action.TOO_LARGE,
            SharedText.action("x".repeat(PasteText.MAX_CHARS + 1)),
        )
    }
}
