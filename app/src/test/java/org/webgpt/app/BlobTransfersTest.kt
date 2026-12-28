package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pins the blob-transfer memory rules with small caps: one transfer may
 * use the whole budget, concurrent transfers share it instead of each
 * taking a full budget of their own, and finishing or abandoning a
 * transfer hands its share back.
 */
class BlobTransfersTest {

    // Per-transfer and held-at-once budgets both 10 chars, chunks of 4.
    private fun transfers() = BlobTransfers(
        maxTransfers = 4,
        maxChunkChars = 4,
        maxB64Chars = 10,
        maxHeldChars = 10,
        idleMs = 1_000L,
        logDrop = {},
    )

    @Test
    fun oneTransferMayUseTheWholeBudget() {
        val t = transfers()
        assertNull(t.append("a", 0, 3, "aaaa", nowMs = 0L))
        assertNull(t.append("a", 1, 3, "bbbb", nowMs = 1L))
        assertEquals("aaaabbbbcc", t.append("a", 2, 3, "cc", nowMs = 2L))
    }

    @Test
    fun concurrentTransfersShareTheBudget() {
        val t = transfers()
        // Two transfers hold 8 of the 10 chars between them.
        assertNull(t.append("a", 0, 3, "aaaa", nowMs = 0L))
        assertNull(t.append("b", 0, 3, "bbbb", nowMs = 1L))
        // A third chunk fits the shared budget exactly.
        assertNull(t.append("a", 1, 3, "cc", nowMs = 2L))
        // The next would push the held total past the budget: that
        // transfer is dropped, the earlier one is untouched.
        assertNull(t.append("b", 1, 3, "dd", nowMs = 3L))
        assertEquals("aaaacc", t.append("a", 2, 3, "", nowMs = 4L))
        // "b" was dropped whole, so its next chunk is out of order
        // for a fresh transfer and starts nothing.
        assertNull(t.append("b", 2, 3, "ee", nowMs = 5L))
    }

    @Test
    fun finishingATransferHandsItsShareBack() {
        val t = transfers()
        assertNull(t.append("a", 0, 2, "aaaa", nowMs = 0L))
        assertNull(t.append("b", 0, 3, "bbbb", nowMs = 1L))
        // "a" finishes and frees its 4 chars...
        assertEquals("aaaacc", t.append("a", 1, 2, "cc", nowMs = 2L))
        // ...so "b" can now grow to the full budget on its own.
        assertNull(t.append("b", 1, 3, "dddd", nowMs = 3L))
        assertEquals("bbbbddddee", t.append("b", 2, 3, "ee", nowMs = 4L))
    }

    @Test
    fun perTransferCapStillAppliesAlone() {
        val t = transfers()
        assertNull(t.append("a", 0, 4, "aaaa", nowMs = 0L))
        assertNull(t.append("a", 1, 4, "bbbb", nowMs = 1L))
        // 8 held + 4 more is past the per-transfer cap: dropped whole.
        assertNull(t.append("a", 2, 4, "cccc", nowMs = 2L))
        assertNull(t.append("a", 3, 4, "dd", nowMs = 3L))
    }

    @Test
    fun idleTransferHandsItsShareBack() {
        val t = transfers()
        assertNull(t.append("a", 0, 3, "aaaa", nowMs = 0L))
        assertNull(t.append("a", 1, 3, "bbbb", nowMs = 1L))
        // "a" holds 8 chars but goes idle; after the timeout its share
        // is swept, so "b" can take the whole budget.
        assertNull(t.append("b", 0, 3, "cccc", nowMs = 2_000L))
        assertNull(t.append("b", 1, 3, "dddd", nowMs = 2_001L))
        assertEquals("ccccddddee", t.append("b", 2, 3, "ee", nowMs = 2_002L))
    }

    @Test
    fun orderAndChunkRulesUnchanged() {
        val t = transfers()
        // A transfer must start at chunk 0, in order, within chunk size.
        assertNull(t.append("a", 1, 2, "aaaa", nowMs = 0L))
        assertNull(t.append("a", 0, 2, "aaaaa", nowMs = 1L))
        assertNull(t.append("a", 0, 2, "aaaa", nowMs = 2L))
        assertNull(t.append("a", 0, 2, "bbbb", nowMs = 3L))
        assertNull(t.append("a", 1, 2, "cc", nowMs = 4L))
    }
}
