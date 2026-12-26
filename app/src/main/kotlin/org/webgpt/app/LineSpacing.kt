package org.webgpt.app

/**
 * Roomy line spacing for message text. On the narrow keypad-phone
 * screen a long reply is a wall of closely packed lines that is easy
 * to lose your place in while paging by keypress, so the
 * left-softkey menu cycles the page helper's line-height for message
 * paragraphs, list items and quotes. 0 means the page's own spacing.
 * Pure logic, JVM-tested.
 */
internal object LineSpacing {
    val LEVELS = intArrayOf(0, 160, 190)
    const val DEFAULT = 0

    /** Nearest known level; unknown/corrupt prefs fall back to page spacing. */
    fun sanitize(value: Int): Int =
        if (value in LEVELS) value else DEFAULT

    /** Next step up, wrapping from the roomiest back to page spacing. */
    fun next(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index + 1) % LEVELS.size]
    }
}
