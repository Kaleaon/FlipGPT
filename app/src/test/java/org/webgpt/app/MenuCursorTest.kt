package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MenuCursorTest {

    @Test
    fun rememberedPositionIsClampedIntoTheMenu() {
        assertEquals(0, MenuCursor.sanitize(0, 25))
        assertEquals(13, MenuCursor.sanitize(13, 25))
        assertEquals(24, MenuCursor.sanitize(24, 25))
        assertEquals(24, MenuCursor.sanitize(99, 25))
        assertEquals(0, MenuCursor.sanitize(-3, 25))
        assertEquals(0, MenuCursor.sanitize(7, 0))
    }

    @Test
    fun freshPressAtEitherEndWraps() {
        assertEquals(24, MenuCursor.wrapTarget(0, -1, 25, 0))
        assertEquals(0, MenuCursor.wrapTarget(24, 1, 25, 0))
    }

    @Test
    fun stepsInsideTheMenuDoNotWrap() {
        assertNull(MenuCursor.wrapTarget(0, 1, 25, 0))
        assertNull(MenuCursor.wrapTarget(24, -1, 25, 0))
        assertNull(MenuCursor.wrapTarget(12, 1, 25, 0))
        assertNull(MenuCursor.wrapTarget(12, -1, 25, 0))
    }

    @Test
    fun holdingTheKeyStopsAtTheEndInsteadOfLooping() {
        assertNull(MenuCursor.wrapTarget(24, 1, 25, 3))
        assertNull(MenuCursor.wrapTarget(0, -1, 25, 1))
    }

    @Test
    fun tinyMenusNeverWrap() {
        assertNull(MenuCursor.wrapTarget(0, 1, 1, 0))
        assertNull(MenuCursor.wrapTarget(0, -1, 0, 0))
    }

    @Test
    fun pageJumpMovesFiveAndClamps() {
        assertEquals(5, MenuCursor.pageJump(0, 1, 25))
        assertEquals(17, MenuCursor.pageJump(12, 1, 25))
        assertEquals(7, MenuCursor.pageJump(12, -1, 25))
        assertEquals(24, MenuCursor.pageJump(22, 1, 25))
        assertEquals(0, MenuCursor.pageJump(3, -1, 25))
        assertEquals(0, MenuCursor.pageJump(9, 1, 0))
    }

    @Test
    fun alphabeticalOrderSortsByLabelAndLeavesOutTheFinder() {
        val labels = listOf("Type a message", "Copy list", "All menu actions A-Z", "Attach file")
        assertEquals(listOf(3, 1, 0), MenuCursor.alphabeticalOrder(labels, 2))
    }

    @Test
    fun alphabeticalOrderCollapsesIdenticalLabelsToTheFirst() {
        val labels = listOf("Stop reading", "Copy list", "Stop reading", "Stop reading")
        assertEquals(listOf(1, 0), MenuCursor.alphabeticalOrder(labels, -1))
    }

    @Test
    fun alphabeticalOrderIgnoresCaseAndKeepsMenuOrderOnTies() {
        val labels = listOf("banana", "Apple", "apple pie")
        assertEquals(listOf(1, 2, 0), MenuCursor.alphabeticalOrder(labels, -1))
    }

    @Test
    fun positionForFindsTheLastChosenActionInTheAzList() {
        val labels = listOf("Type a message", "Copy list", "All menu actions A-Z", "Attach file")
        val order = MenuCursor.alphabeticalOrder(labels, 2)
        assertEquals(0, MenuCursor.positionFor(order, labels, 3))
        assertEquals(2, MenuCursor.positionFor(order, labels, 0))
        // The finder itself and stale positions open at the top.
        assertEquals(0, MenuCursor.positionFor(order, labels, 2))
        assertEquals(0, MenuCursor.positionFor(order, labels, 99))
    }

    @Test
    fun letterJumpFindsTheNextEntryStartingWithThatKeysLetters() {
        val labels = listOf("Attach file", "Copy list", "Find in page", "Type a message")
        // 2 is A-C: from the top the next match wraps to Attach.
        assertEquals(0, MenuCursor.letterJump(labels, 3, 2))
        // Pressing again steps to the following A-C entry.
        assertEquals(1, MenuCursor.letterJump(labels, 0, 2))
        // 3 is D-F lands on Find in page from anywhere before it.
        assertEquals(2, MenuCursor.letterJump(labels, 0, 3))
        assertEquals(2, MenuCursor.letterJump(labels, 2, 3))
    }

    @Test
    fun letterJumpIgnoresCaseAndLeadingSpace() {
        val labels = listOf("  banana", "Apple")
        assertEquals(0, MenuCursor.letterJump(labels, 1, 2))
    }

    @Test
    fun letterJumpStartsFromTheTopWhenNothingIsSelected() {
        val labels = listOf("Copy list", "Attach file")
        assertEquals(0, MenuCursor.letterJump(labels, -1, 2))
    }

    @Test
    fun letterJumpIsNullWithoutLettersOrMatches() {
        val labels = listOf("Attach file", "Copy list")
        assertNull(MenuCursor.letterJump(labels, 0, 0))
        assertNull(MenuCursor.letterJump(labels, 0, 1))
        assertNull(MenuCursor.letterJump(labels, 0, 9))
        assertNull(MenuCursor.letterJump(emptyList(), 0, 2))
    }

    @Test
    fun positionForLandsCollapsedDuplicatesOnTheirLabel() {
        val labels = listOf("Stop reading", "Copy list", "Stop reading")
        val order = MenuCursor.alphabeticalOrder(labels, -1)
        assertEquals(1, MenuCursor.positionFor(order, labels, 2))
    }
}
