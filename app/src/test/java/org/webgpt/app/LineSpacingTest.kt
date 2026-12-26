package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LineSpacingTest {

    @Test
    fun defaultIsPageSpacing() {
        assertEquals(0, LineSpacing.sanitize(LineSpacing.DEFAULT))
        assertEquals(0, LineSpacing.DEFAULT)
    }

    @Test
    fun cyclingSpreadsThenWrapsBackToPage() {
        assertEquals(160, LineSpacing.next(0))
        assertEquals(190, LineSpacing.next(160))
        assertEquals(0, LineSpacing.next(190))
    }

    @Test
    fun unknownValuesFallBackToPageSpacing() {
        assertEquals(0, LineSpacing.sanitize(100))
        assertEquals(0, LineSpacing.sanitize(999))
        assertEquals(160, LineSpacing.next(999))
    }
}
