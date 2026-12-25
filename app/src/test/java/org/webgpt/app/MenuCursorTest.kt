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
    fun recordRecentKeyPutsTheChosenActionFirstOnce() {
        assertEquals(listOf("find"), MenuCursor.recordRecentKey(emptyList(), "find"))
        assertEquals(
            listOf("find", "attach", "paste"),
            MenuCursor.recordRecentKey(listOf("attach", "paste"), "find"),
        )
        // Choosing it again moves it to the front, never duplicates.
        assertEquals(
            listOf("paste", "attach", "find"),
            MenuCursor.recordRecentKey(listOf("attach", "paste", "find"), "paste"),
        )
    }

    @Test
    fun recordRecentKeyCapsAtEight() {
        val full = (1..MenuCursor.RECENT_MAX).map { "action$it" }
        val next = MenuCursor.recordRecentKey(full, "newest")
        assertEquals(MenuCursor.RECENT_MAX, next.size)
        assertEquals("newest", next.first())
        assertEquals("action${MenuCursor.RECENT_MAX - 1}", next.last())
    }

    @Test
    fun parseRecentStoredReadsKeysInMenuOrder() {
        val keys = listOf("composer", "paste", "find", "recent", "az", "help")
        assertEquals(emptyList<Int>(), MenuCursor.parseRecentStored(null, keys, setOf(3, 4)))
        assertEquals(emptyList<Int>(), MenuCursor.parseRecentStored("", keys, setOf(3, 4)))
        assertEquals(
            listOf(2, 0),
            MenuCursor.parseRecentStored("find,composer", keys, setOf(3, 4)),
        )
    }

    @Test
    fun parseRecentStoredSurvivesAMenuInsertion() {
        // Stored when the menu was composer/paste/find; a later build
        // inserts "attach" ahead of find. The same actions must come
        // back, at their new positions — not whatever now sits at
        // the old ones.
        val stored = "find,paste"
        val keysAfterInsert = listOf("composer", "paste", "attach", "find")
        assertEquals(
            listOf(3, 1),
            MenuCursor.parseRecentStored(stored, keysAfterInsert, emptySet()),
        )
    }

    @Test
    fun parseRecentStoredDropsJunkDoorwaysAndRemovedActions() {
        val keys = listOf("composer", "paste", "find", "recent", "az", "help")
        // An unknown key, a doorway key, a repeat, and blank tokens
        // all drop out.
        assertEquals(
            listOf(2, 1),
            MenuCursor.parseRecentStored(
                "find, gone, recent, paste, find,, ",
                keys,
                setOf(3, 4),
            ),
        )
    }

    @Test
    fun parseRecentStoredStillReadsLegacyPositions() {
        val keys = listOf("composer", "paste", "find", "recent", "az", "help")
        // A list an older build stored as positions reads as those
        // positions in this menu; junk, a doorway, a repeat, and a
        // position past the end drop out.
        assertEquals(
            listOf(2, 0),
            MenuCursor.parseRecentStored("2, x, 3, 0, 2, 999, -1", keys, setOf(3, 4)),
        )
        assertEquals(true, MenuCursor.isLegacyRecent("2,0"))
        assertEquals(false, MenuCursor.isLegacyRecent("find,composer"))
        assertEquals(false, MenuCursor.isLegacyRecent(null))
        assertEquals(false, MenuCursor.isLegacyRecent(""))
    }

    @Test
    fun serializeRecentRoundTripsThroughKeys() {
        val keys = listOf("composer", "paste", "find", "recent", "az", "help")
        assertEquals("find,composer", MenuCursor.serializeRecent(listOf(2, 0), keys))
        // Positions outside the menu are dropped, never stored.
        assertEquals("find", MenuCursor.serializeRecent(listOf(2, 99), keys))
        assertEquals(
            listOf(2, 0),
            MenuCursor.parseRecentStored(
                MenuCursor.serializeRecent(listOf(2, 0), keys),
                keys,
                setOf(3, 4),
            ),
        )
    }

    @Test
    fun recentDisplayCollapsesIdenticalLabelsToTheNewest() {
        val labels = listOf("Stop reading", "Copy list", "Stop reading")
        assertEquals(listOf(2, 1), MenuCursor.recentDisplay(labels, listOf(2, 1, 0)))
        assertEquals(emptyList<Int>(), MenuCursor.recentDisplay(labels, listOf(99)))
    }

    @Test
    fun positionForLandsCollapsedDuplicatesOnTheirLabel() {
        val labels = listOf("Stop reading", "Copy list", "Stop reading")
        val order = MenuCursor.alphabeticalOrder(labels, -1)
        assertEquals(1, MenuCursor.positionFor(order, labels, 2))
    }

    @Test
    fun searchActionsNeedsEveryWordAndIgnoresCaseAndPunctuation() {
        val labels = listOf(
            "Copy table", "Copy list", "Read table aloud",
            "All menu actions A-Z", "Find a menu action",
        )
        assertEquals(listOf(0), MenuCursor.searchActions(labels, "copy table", 4))
        assertEquals(listOf(0, 2), MenuCursor.searchActions(labels, "TABLE", 4))
        assertEquals(listOf(3), MenuCursor.searchActions(labels, "a-z", 4))
        // The search entry itself never matches, even by its own name.
        assertEquals(
            emptyList<Int>(),
            MenuCursor.searchActions(labels, "find a menu action", 4),
        )
    }

    @Test
    fun searchActionsRanksPhraseThenWordStartsThenSubstrings() {
        val labels = listOf(
            "Share highlighted link", "Copy link", "Link list",
            "Blink twice",
        )
        // "Link list" starts with the search; "Share highlighted
        // link" and "Copy link" have it at a word start and keep
        // menu order; "Blink" only contains it.
        assertEquals(
            listOf(2, 0, 1, 3),
            MenuCursor.searchActions(labels, "link", -1),
        )
    }

    @Test
    fun searchActionsCollapsesDuplicatesAndBlankMatchesNothing() {
        val labels = listOf("Stop reading", "Read code", "Stop reading")
        assertEquals(listOf(0), MenuCursor.searchActions(labels, "stop", -1))
        assertEquals(
            emptyList<Int>(), MenuCursor.searchActions(labels, "  ", -1)
        )
        assertEquals(
            emptyList<Int>(), MenuCursor.searchActions(labels, "zzz", -1)
        )
    }
}
