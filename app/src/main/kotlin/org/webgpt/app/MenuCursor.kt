package org.webgpt.app

/**
 * Cursor rules for the left-softkey menu on a keypad phone. The menu
 * has grown past twenty entries, so reopening it at the top every
 * time makes repeated actions (Next message, Text size, Find next)
 * a long scroll each round. The menu therefore reopens on the entry
 * last chosen, Up/Down wrap around the ends (one fresh press, so
 * holding the key still stops at the end), and Left/Right jump a
 * page at a time. Pure logic, JVM-tested.
 */
internal object MenuCursor {
    /** Entries one Left/Right page jump moves. */
    const val PAGE_SIZE = 5

    /** A remembered position clamped into a menu of [count] entries. */
    fun sanitize(remembered: Int, count: Int): Int =
        if (count <= 0) 0 else remembered.coerceIn(0, count - 1)

    /**
     * Where a wrap-around step lands, or null when the step stays
     * inside the menu and the list should move normally. Only a
     * fresh press wraps ([repeatCount] 0): holding Down runs to the
     * last entry and stops there instead of looping forever.
     */
    fun wrapTarget(
        current: Int,
        delta: Int,
        count: Int,
        repeatCount: Int,
    ): Int? {
        if (count <= 1 || repeatCount > 0) return null
        return when {
            delta < 0 && current <= 0 -> count - 1
            delta > 0 && current >= count - 1 -> 0
            else -> null
        }
    }

    /** A Left/Right page jump, clamped at either end (never wraps). */
    fun pageJump(current: Int, direction: Int, count: Int): Int {
        if (count <= 0) return 0
        val from = sanitize(current, count)
        return (from + direction * PAGE_SIZE).coerceIn(0, count - 1)
    }
}
