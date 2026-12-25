package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeScrollTest {

    @Test
    fun volumeUpScrollsBackAndDownScrollsOnward() {
        assertEquals(-1, VolumeScroll.direction(volumeUp = true))
        assertEquals(1, VolumeScroll.direction(volumeUp = false))
    }

    @Test
    fun offByDefaultMeansVolumeKeysStayVolumeKeys() {
        assertFalse(VolumeScroll.shouldScroll(enabled = false, readingAloud = false))
        assertFalse(VolumeScroll.shouldScroll(enabled = false, readingAloud = true))
    }

    @Test
    fun optedInScrollsExceptWhileReadingAloud() {
        assertTrue(VolumeScroll.shouldScroll(enabled = true, readingAloud = false))
        assertFalse(VolumeScroll.shouldScroll(enabled = true, readingAloud = true))
    }
}
