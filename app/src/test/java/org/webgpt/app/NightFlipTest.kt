package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightFlipTest {

    @Test
    fun firstObservationCountsAsAFlip() {
        assertTrue(NightFlip().observe(isNight = false))
        assertTrue(NightFlip().observe(isNight = true))
    }

    @Test
    fun sameModeAgainIsNotAFlip() {
        val flip = NightFlip()
        flip.observe(isNight = true)
        assertFalse(flip.observe(isNight = true))
        assertFalse(flip.observe(isNight = true))
    }

    @Test
    fun eachChangeOfModeIsAFlip() {
        val flip = NightFlip()
        flip.observe(isNight = false)
        assertTrue(flip.observe(isNight = true))
        assertTrue(flip.observe(isNight = false))
        assertFalse(flip.observe(isNight = false))
    }

    @Test
    fun onlyAnOutrightYesIsNight() {
        assertTrue(NightFlip.isNight(NightFlip.NIGHT_YES))
        assertFalse(NightFlip.isNight(NightFlip.NIGHT_NO))
        assertFalse(NightFlip.isNight(0))
    }

    @Test
    fun otherUiModeBitsDoNotCount() {
        // UI_MODE_TYPE bits (car, desk, television...) share the
        // same field and must not read as night, or hide it.
        assertTrue(NightFlip.isNight(NightFlip.NIGHT_YES or 0x03))
        assertFalse(NightFlip.isNight(NightFlip.NIGHT_NO or 0x03))
        assertFalse(NightFlip.isNight(0x03))
    }
}
