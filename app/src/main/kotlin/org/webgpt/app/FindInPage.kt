package org.webgpt.app

/**
 * Find-in-page decisions, kept pure for JVM tests. A keypad phone has no
 * Ctrl+F and no touch find bar, so the left-softkey menu carries Find:
 * the first search for a word highlights every match in the WebView,
 * and choosing Find again with the same word steps to the next match
 * instead of restarting from the top of a long chat.
 */
internal object FindInPage {

    enum class Action { EMPTY, NEW_SEARCH, NEXT, PREVIOUS }

    /** Surrounding spaces from multi-tap typing are never part of a word. */
    fun normalize(query: String?): String = query?.trim().orEmpty()

    /**
     * [activeQuery] is the word already highlighted, [sameView] whether
     * those highlights live in the WebView now on screen (a popup and
     * the main page keep separate highlights, so switching views always
     * starts a fresh search).
     */
    fun action(
        query: String?,
        activeQuery: String?,
        sameView: Boolean,
        forward: Boolean,
    ): Action {
        val normalized = normalize(query)
        if (normalized.isEmpty()) return Action.EMPTY
        if (!sameView || normalized != normalize(activeQuery)) {
            return Action.NEW_SEARCH
        }
        return if (forward) Action.NEXT else Action.PREVIOUS
    }

    /**
     * 1-based match number for the toast, or null when there is nothing
     * to report. The WebView reports a 0-based ordinal that can briefly
     * sit outside the match count while counting finishes.
     */
    fun displayOrdinal(activeMatchOrdinal: Int, numberOfMatches: Int): Int? {
        if (numberOfMatches <= 0) return null
        return (activeMatchOrdinal + 1).coerceIn(1, numberOfMatches)
    }
}
