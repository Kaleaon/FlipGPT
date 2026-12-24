package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class TextZoomTest {

    @Test
    fun defaultIsAHundredPercent() {
        assertEquals(100, TextZoom.sanitize(TextZoom.DEFAULT))
        assertEquals(100, TextZoom.DEFAULT)
    }

    @Test
    fun cyclingStepsUpAndWraps() {
        assertEquals(100, TextZoom.next(85))
        assertEquals(115, TextZoom.next(100))
        assertEquals(130, TextZoom.next(115))
        assertEquals(150, TextZoom.next(130))
        assertEquals(85, TextZoom.next(150))
    }

    @Test
    fun unknownValuesFallBackToDefault() {
        assertEquals(100, TextZoom.sanitize(0))
        assertEquals(100, TextZoom.sanitize(999))
        assertEquals(115, TextZoom.next(999))
    }
}
