package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class KeptDraftTest {

    @Test
    fun nothingKeptOffersOnlyKeep() {
        assertEquals(listOf(KeptDraft.Choice.KEEP), KeptDraft.choices(null))
        assertEquals(listOf(KeptDraft.Choice.KEEP), KeptDraft.choices(""))
        assertEquals(listOf(KeptDraft.Choice.KEEP), KeptDraft.choices("  \n "))
    }

    @Test
    fun keptDraftOffersRestoreAndDiscard() {
        assertEquals(
            listOf(
                KeptDraft.Choice.KEEP,
                KeptDraft.Choice.RESTORE,
                KeptDraft.Choice.DISCARD,
            ),
            KeptDraft.choices("half a message"),
        )
    }

    @Test
    fun blankCurrentDraftKeepsNothing() {
        assertEquals(
            KeptDraft.KeepAction.EMPTY,
            KeptDraft.keepAction(null, null),
        )
        assertEquals(
            KeptDraft.KeepAction.EMPTY,
            KeptDraft.keepAction("  ", "kept"),
        )
    }

    @Test
    fun firstKeepNeedsNoConfirm() {
        assertEquals(
            KeptDraft.KeepAction.KEEP,
            KeptDraft.keepAction("draft", null),
        )
        assertEquals(
            KeptDraft.KeepAction.KEEP,
            KeptDraft.keepAction("draft", ""),
        )
    }

    @Test
    fun replacingADifferentKeptDraftAsksFirst() {
        assertEquals(
            KeptDraft.KeepAction.CONFIRM_OVERWRITE,
            KeptDraft.keepAction("new draft", "old kept draft"),
        )
    }

    @Test
    fun keepingTheSameTextAgainIsANoOp() {
        assertEquals(
            KeptDraft.KeepAction.SAME,
            KeptDraft.keepAction("same", "same"),
        )
    }

    @Test
    fun hugeDraftIsRefusedWhole() {
        assertEquals(
            KeptDraft.KeepAction.TOO_LARGE,
            KeptDraft.keepAction("x".repeat(KeptDraft.MAX_CHARS + 1), null),
        )
        assertEquals(
            KeptDraft.KeepAction.KEEP,
            KeptDraft.keepAction("x".repeat(KeptDraft.MAX_CHARS), null),
        )
    }
}
