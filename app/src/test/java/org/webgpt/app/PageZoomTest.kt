package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PageZoomTest {

    @Test
    fun defaultIsFullSize() {
        assertEquals(100, PageZoom.DEFAULT)
        assertEquals(100, PageZoom.sanitize(100))
    }

    @Test
    fun cyclingStepsUpAndWraps() {
        assertEquals(115, PageZoom.next(100))
        assertEquals(150, PageZoom.next(130))
        assertEquals(60, PageZoom.next(150))
        assertEquals(75, PageZoom.next(60))
    }

    @Test
    fun unknownValuesFallBackToFullSize() {
        assertEquals(100, PageZoom.sanitize(0))
        assertEquals(100, PageZoom.sanitize(999))
        assertEquals(115, PageZoom.next(999))
    }

    @Test
    fun ratioMovesBetweenLevels() {
        assertEquals(1.15f, PageZoom.ratio(100, 115), 0.0001f)
        assertEquals(0.4f, PageZoom.ratio(150, 60), 0.0001f)
        assertEquals(1.0f, PageZoom.ratio(999, 100), 0.0001f)
    }

    @Test
    fun initialScaleAccountsForDensity() {
        // 100% must match the WebView default scale (the density),
        // not shrink the page on a dense screen.
        assertEquals(100, PageZoom.initialScale(100, 1.0f))
        assertEquals(150, PageZoom.initialScale(100, 1.5f))
        assertEquals(90, PageZoom.initialScale(60, 1.5f))
        assertEquals(225, PageZoom.initialScale(150, 1.5f))
    }

    @Test
    fun implausibleDensityFallsBackToOne() {
        assertEquals(100, PageZoom.initialScale(100, 0.0f))
        assertEquals(100, PageZoom.initialScale(100, Float.NaN))
        assertEquals(60, PageZoom.initialScale(60, 99.0f))
    }
}
