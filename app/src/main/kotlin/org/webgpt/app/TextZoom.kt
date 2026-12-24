package org.webgpt.app

/**
 * Page text size for keypad phones. Pinch zoom is unreachable without a
 * touchscreen, so the left-softkey menu cycles WebSettings.textZoom
 * through fixed steps instead. Pure logic, JVM-tested.
 */
internal object TextZoom {
    val LEVELS = intArrayOf(85, 100, 115, 130, 150)
    const val DEFAULT = 100

    /** Nearest known level; unknown/corrupt prefs fall back to 100. */
    fun sanitize(value: Int): Int =
        if (value in LEVELS) value else DEFAULT

    /** Next step up, wrapping from the largest back to the smallest. */
    fun next(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index + 1) % LEVELS.size]
    }
}
