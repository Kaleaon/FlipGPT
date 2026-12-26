package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenBrightnessTest {

    @Test
    fun defaultFollowsPhoneSetting() {
        assertEquals(0, ScreenBrightness.DEFAULT)
        assertEquals(0, ScreenBrightness.sanitize(0))
        assertEquals(-1.0f, ScreenBrightness.windowValue(0), 0.0001f)
    }

    @Test
    fun cyclingStepsUpAndWrapsToPhoneSetting() {
        assertEquals(25, ScreenBrightness.next(0))
        assertEquals(55, ScreenBrightness.next(40))
        assertEquals(100, ScreenBrightness.next(85))
        assertEquals(0, ScreenBrightness.next(100))
    }

    @Test
    fun unknownValuesFallBackToPhoneSetting() {
        assertEquals(0, ScreenBrightness.sanitize(1))
        assertEquals(0, ScreenBrightness.sanitize(999))
        assertEquals(0, ScreenBrightness.sanitize(-50))
        assertEquals(25, ScreenBrightness.next(999))
        assertEquals(-1.0f, ScreenBrightness.windowValue(999), 0.0001f)
    }

    @Test
    fun windowValueIsThePercentFraction() {
        assertEquals(0.25f, ScreenBrightness.windowValue(25), 0.0001f)
        assertEquals(0.55f, ScreenBrightness.windowValue(55), 0.0001f)
        assertEquals(1.0f, ScreenBrightness.windowValue(100), 0.0001f)
    }
}
