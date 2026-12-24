package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FindInPageTest {

    @Test
    fun blankQueryNeverSearches() {
        assertEquals(
            FindInPage.Action.EMPTY,
            FindInPage.action("  ", activeQuery = null, sameView = true, forward = true),
        )
        assertEquals(
            FindInPage.Action.EMPTY,
            FindInPage.action(null, activeQuery = "cat", sameView = true, forward = false),
        )
    }

    @Test
    fun firstSearchForAWordIsNew() {
        assertEquals(
            FindInPage.Action.NEW_SEARCH,
            FindInPage.action("cat", activeQuery = null, sameView = true, forward = true),
        )
        assertEquals(
            FindInPage.Action.NEW_SEARCH,
            FindInPage.action("dog", activeQuery = "cat", sameView = true, forward = true),
        )
    }

    @Test
    fun sameWordStepsInsteadOfRestarting() {
        assertEquals(
            FindInPage.Action.NEXT,
            FindInPage.action("cat", activeQuery = "cat", sameView = true, forward = true),
        )
        assertEquals(
            FindInPage.Action.PREVIOUS,
            FindInPage.action(" cat ", activeQuery = "cat", sameView = true, forward = false),
        )
    }

    @Test
    fun switchingBetweenPopupAndMainPageStartsFresh() {
        assertEquals(
            FindInPage.Action.NEW_SEARCH,
            FindInPage.action("cat", activeQuery = "cat", sameView = false, forward = true),
        )
    }

    @Test
    fun matchNumberIsOneBasedAndClamped() {
        assertEquals(1, FindInPage.displayOrdinal(0, 12))
        assertEquals(12, FindInPage.displayOrdinal(11, 12))
        assertEquals(12, FindInPage.displayOrdinal(99, 12))
        assertEquals(1, FindInPage.displayOrdinal(-1, 12))
        assertNull(FindInPage.displayOrdinal(0, 0))
    }
}
