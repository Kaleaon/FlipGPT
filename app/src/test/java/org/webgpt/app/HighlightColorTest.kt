package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class HighlightColorTest {

    @Test
    fun defaultKeepsTheOriginalOrange() {
        assertEquals(0, HighlightColor.DEFAULT)
        assertEquals("orange", HighlightColor.sanitize(HighlightColor.DEFAULT).key)
        assertEquals("#F09609", HighlightColor.sanitize(HighlightColor.DEFAULT).hex)
    }

    @Test
    fun cyclingStepsThroughAndWraps() {
        assertEquals("pink", HighlightColor.next(0).key)
        assertEquals("green", HighlightColor.next(1).key)
        assertEquals("purple", HighlightColor.next(2).key)
        assertEquals("orange", HighlightColor.next(3).key)
    }

    @Test
    fun unknownValuesFallBackToOrange() {
        assertEquals("orange", HighlightColor.sanitize(-1).key)
        assertEquals("orange", HighlightColor.sanitize(99).key)
        assertEquals("pink", HighlightColor.next(99).key)
    }

    @Test
    fun everyChoiceHasAUniqueKeyAndHex() {
        assertEquals(
            HighlightColor.CHOICES.size,
            HighlightColor.CHOICES.map { it.key }.toSet().size,
        )
        assertEquals(
            HighlightColor.CHOICES.size,
            HighlightColor.CHOICES.map { it.hex }.toSet().size,
        )
    }
}
