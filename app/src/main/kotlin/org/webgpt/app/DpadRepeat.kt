package org.webgpt.app

/**
 * Pace rules for a held D-pad key. Android repeats a held key about
 * every 50 ms after the first delay, and every repeat here used to
 * queue its own JS round-trip (editing check, then scroll or step).
 * One page-scroll is 65% of the screen, so a one-second hold queued
 * a dozen of them and the page kept jumping after the key was let
 * go — the same jammed-movement feel as a stuck highlight, from the
 * queue instead of the cursor.
 *
 * A fresh press always runs at once. Repeats run at a steady,
 * readable pace instead: scrolling slower than stepping, because a
 * scroll moves most of a screen while a step moves one highlight.
 * Repeats that arrive early are dropped, never queued, so letting
 * go stops the movement where it is. While a text field is really
 * focused the caller skips this gate entirely — holding Left/Right
 * to move the caret keeps the phone's own repeat rate.
 * Pure logic, JVM-tested.
 */
internal object DpadRepeat {
    /** Minimum gap between held-key page scrolls (Up/Down). */
    const val SCROLL_INTERVAL_MS = 240L

    /** Minimum gap between held-key highlight steps (Left/Right). */
    const val STEP_INTERVAL_MS = 150L

    /**
     * Whether this key event should act now. [repeatCount] 0 is a
     * fresh press and always acts; a repeat acts only once
     * [intervalMs] has passed since the last action that ran
     * ([lastRunMs], in the same monotonic clock as [eventTimeMs]).
     * A repeat with no recorded last run acts, so a lost timestamp
     * can never wedge the D-pad.
     */
    fun shouldRun(
        repeatCount: Int,
        eventTimeMs: Long,
        lastRunMs: Long,
        intervalMs: Long,
    ): Boolean {
        if (repeatCount <= 0) return true
        if (lastRunMs <= 0L) return true
        return eventTimeMs - lastRunMs >= intervalMs
    }
}
