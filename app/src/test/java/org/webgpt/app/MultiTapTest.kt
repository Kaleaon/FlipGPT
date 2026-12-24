package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MultiTapTest {

    // Stand-in key codes; MultiTap never sees Android constants.
    private val del = 100
    private val star = 101
    private val cycles = mapOf(
        0 to " 0",
        2 to "abc2",
        3 to "def3",
        star to ".,?!'@*",
    )

    private fun press(state: MultiTap.State, code: Int) =
        MultiTap.press(state, code, del, star, cycles)

    @Test
    fun sameKeyCyclesAndWraps() {
        val state = MultiTap.State()
        assertEquals(MultiTap.Action.Insert("a"), press(state, 2))
        assertEquals(MultiTap.Action.ReplaceLast("b"), press(state, 2))
        assertEquals(MultiTap.Action.ReplaceLast("c"), press(state, 2))
        assertEquals(MultiTap.Action.ReplaceLast("2"), press(state, 2))
        assertEquals(MultiTap.Action.ReplaceLast("a"), press(state, 2))
    }

    @Test
    fun differentKeyCommitsAndStartsFresh() {
        val state = MultiTap.State()
        assertEquals(MultiTap.Action.Insert("a"), press(state, 2))
        assertEquals(MultiTap.Action.Insert("d"), press(state, 3))
        // The 2 key starts over instead of resuming its old cycle.
        assertEquals(MultiTap.Action.Insert("a"), press(state, 2))
    }

    @Test
    fun commitEndsTheCycleWindow() {
        val state = MultiTap.State()
        press(state, 2)
        MultiTap.commit(state)
        assertEquals(MultiTap.Action.Insert("a"), press(state, 2))
    }

    @Test
    fun abcNextCapitalizesOneCharacterOnly() {
        val state = MultiTap.State(MultiTap.MODE_ABC_NEXT)
        assertEquals(MultiTap.Action.Insert("A"), press(state, 2))
        // Still cycling the same key keeps the capital.
        assertEquals(MultiTap.Action.ReplaceLast("B"), press(state, 2))
        MultiTap.commit(state)
        assertEquals(MultiTap.MODE_ABC, state.mode)
        assertEquals(MultiTap.Action.Insert("d"), press(state, 3))
    }

    @Test
    fun upperModeStaysUpper() {
        val state = MultiTap.State(MultiTap.MODE_ABC_UPPER)
        assertEquals(MultiTap.Action.Insert("A"), press(state, 2))
        MultiTap.commit(state)
        assertEquals(MultiTap.MODE_ABC_UPPER, state.mode)
        assertEquals(MultiTap.Action.Insert("D"), press(state, 3))
    }

    @Test
    fun numericModeInsertsDigitsButStarStillCycles() {
        val state = MultiTap.State(MultiTap.MODE_123)
        assertEquals(MultiTap.Action.Insert("2"), press(state, 2))
        assertEquals(MultiTap.Action.Insert("2"), press(state, 2))
        assertEquals(MultiTap.Action.Insert("."), press(state, star))
        assertEquals(MultiTap.Action.ReplaceLast(","), press(state, star))
    }

    @Test
    fun deleteClearsPendingAndKeepsMode() {
        val state = MultiTap.State(MultiTap.MODE_ABC_NEXT)
        press(state, 2)
        assertEquals(MultiTap.Action.DeleteBackward, press(state, del))
        assertEquals(MultiTap.MODE_ABC_NEXT, state.mode)
        // Next press is a fresh capital, not a cycle of the deleted one.
        assertEquals(MultiTap.Action.Insert("A"), press(state, 2))
    }

    @Test
    fun unknownKeyDoesNothing() {
        val state = MultiTap.State()
        assertEquals(MultiTap.Action.None, press(state, 99))
    }

    @Test
    fun poundCyclesModesAndCommitsFirst() {
        val state = MultiTap.State()
        press(state, 2)
        assertEquals(MultiTap.MODE_ABC_NEXT, MultiTap.cycleMode(state))
        // The pending 'a' was committed, so 2 starts a fresh capital.
        assertEquals(MultiTap.Action.Insert("A"), press(state, 2))
        // Committing the Abc capital drops to abc first, so # lands
        // back on Abc; pressing it again (nothing pending) reaches ABC.
        assertEquals(MultiTap.MODE_ABC_NEXT, MultiTap.cycleMode(state))
        assertEquals(MultiTap.MODE_ABC_UPPER, MultiTap.cycleMode(state))
        assertEquals(MultiTap.MODE_123, MultiTap.cycleMode(state))
        assertEquals(MultiTap.MODE_ABC, MultiTap.cycleMode(state))
    }

    @Test
    fun surfacesDoNotSharePendingState() {
        val page = MultiTap.State()
        val find = MultiTap.State()
        press(page, 2)
        // The Find box's first 2 is an insert, not a cycle of the page's.
        assertEquals(MultiTap.Action.Insert("a"), press(find, 2))
        assertEquals(MultiTap.Action.ReplaceLast("b"), press(page, 2))
    }
}
