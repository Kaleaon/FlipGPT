package org.webgpt.app

/**
 * How far one D-pad Up/Down press scrolls, as a percent of the
 * visible height. There is no swipe or scrollbar drag on a keypad,
 * so the fixed step is the whole reading pace: too big loses the
 * place in a long reply, too small means press after press. The
 * left-softkey menu cycles fixed steps instead. Pure logic,
 * JVM-tested.
 */
internal object ScrollAmount {
    val LEVELS = intArrayOf(25, 40, 65, 85, 100)
    const val DEFAULT = 65

    /** Nearest known level; unknown/corrupt prefs fall back to 65. */
    fun sanitize(value: Int): Int =
        if (value in LEVELS) value else DEFAULT

    /** Next step up, wrapping from the largest back to the smallest. */
    fun next(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index + 1) % LEVELS.size]
    }
}
