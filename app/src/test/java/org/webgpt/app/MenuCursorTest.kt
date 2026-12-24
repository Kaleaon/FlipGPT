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
}
