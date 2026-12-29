package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardShortcutsTest {

    @Test
    fun noKeyIsListedTwiceForTheSamePress() {
        val presses = KeyboardShortcuts.entries.map { it.keyCode to it.shift }
        assertEquals(presses.size, presses.toSet().size)
    }

    @Test
    fun everyKindIsListedOnce() {
        val kinds = KeyboardShortcuts.entries.map { it.kind }
        assertEquals(KeyboardShortcuts.Kind.values().size, kinds.size)
        assertEquals(kinds.size, kinds.toSet().size)
    }

    @Test
    fun theFlipKeysLeadTheList() {
        // Menu, Back, Search and Call are the keys a flip-phone
        // owner reaches for first, so the helper lists them first.
        assertEquals(
            listOf(
                KeyboardShortcuts.Kind.OPEN_MENU,
                KeyboardShortcuts.Kind.BACK,
                KeyboardShortcuts.Kind.FIND_IN_PAGE,
                KeyboardShortcuts.Kind.VOICE,
            ),
            KeyboardShortcuts.entries.take(4).map { it.kind },
        )
    }

    @Test
    fun tabStepsForwardAndShiftTabStepsBack() {
        val tab = KeyboardShortcuts.entries.filter {
            it.kind == KeyboardShortcuts.Kind.NEXT_HIGHLIGHT_TAB ||
                it.kind == KeyboardShortcuts.Kind.PREVIOUS_HIGHLIGHT_TAB
        }
        assertEquals(2, tab.size)
        assertEquals(tab[0].keyCode, tab[1].keyCode)
        assertTrue(!tab[0].shift)
        assertTrue(tab[1].shift)
    }

    @Test
    fun onlyShiftTabCarriesAModifier() {
        // No modifier combinations are bound, so none may be
        // advertised beyond the Shift+Tab the key layer honours.
        val shifted = KeyboardShortcuts.entries.filter { it.shift }
        assertEquals(1, shifted.size)
        assertEquals(
            KeyboardShortcuts.Kind.PREVIOUS_HIGHLIGHT_TAB,
            shifted.single().kind,
        )
    }

    @Test
    fun everyKeyCodeIsReal() {
        assertTrue(KeyboardShortcuts.entries.all { it.keyCode > 0 })
    }
}
