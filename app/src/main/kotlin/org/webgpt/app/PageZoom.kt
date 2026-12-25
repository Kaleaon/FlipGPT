package org.webgpt.app

import kotlin.math.roundToInt

/**
 * Whole-page zoom for keypad phones. Text size (see TextZoom) only
 * grows the words; fitting a wide table or code block on a 480-wide
 * screen, or making small page buttons bigger, needs the page itself
 * scaled — pinch zoom on a touchscreen, a menu step here. Pure
 * logic, JVM-tested.
 */
internal object PageZoom {
    val LEVELS = intArrayOf(60, 75, 90, 100, 115, 130, 150)
    const val DEFAULT = 100

    /** Nearest known level; unknown/corrupt prefs fall back to 100. */
    fun sanitize(value: Int): Int =
        if (value in LEVELS) value else DEFAULT

    /** Next step up, wrapping from the largest back to the smallest. */
    fun next(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index + 1) % LEVELS.size]
    }

    /**
     * Factor for WebView.zoomBy to move the page already on screen
     * from [current] to [next] without reloading it.
     */
    fun ratio(current: Int, next: Int): Float =
        sanitize(next).toFloat() / sanitize(current).toFloat()

    /**
     * Value for WebView.setInitialScale, which — unlike the viewport
     * meta tag — ignores screen density, so the level is scaled by
     * [density] here: 100% then matches the WebView's own default
     * scale instead of shrinking the page on a dense screen. A
     * missing/implausible density falls back to 1.
     */
    fun initialScale(level: Int, density: Float): Int {
        val safeDensity = if (density in 0.5f..4.0f) density else 1.0f
        return (sanitize(level) * safeDensity).roundToInt()
    }
}
