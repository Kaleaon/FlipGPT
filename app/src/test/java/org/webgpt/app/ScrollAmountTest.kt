package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollAmountTest {

    @Test
    fun defaultKeepsTheOldFixedStep() {
        assertEquals(65, ScrollAmount.DEFAULT)
        assertEquals(65, ScrollAmount.sanitize(ScrollAmount.DEFAULT))
    }

    @Test
    fun cyclingStepsUpAndWraps() {
        assertEquals(40, ScrollAmount.next(25))
        assertEquals(65, ScrollAmount.next(40))
        assertEquals(85, ScrollAmount.next(65))
        assertEquals(100, ScrollAmount.next(85))
        assertEquals(25, ScrollAmount.next(100))
    }

    @Test
    fun unknownValuesFallBackToDefault() {
        assertEquals(65, ScrollAmount.sanitize(0))
        assertEquals(65, ScrollAmount.sanitize(50))
        assertEquals(65, ScrollAmount.sanitize(999))
        assertEquals(85, ScrollAmount.next(999))
    }
}
