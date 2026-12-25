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

    /** Actions kept in the Recent actions list. */
    const val RECENT_MAX = 8

    /**
     * [chosen] moved to the front of the recent-actions list: newest
     * first, each action once, capped at [RECENT_MAX] so the list
     * stays one short screenful on a flip phone. Actions are stored
     * by stable key, never by menu position: inserting a new entry
     * into the menu must not silently turn yesterday's Recent list
     * into different actions.
     */
    fun recordRecentKey(existing: List<String>, chosen: String): List<String> =
        (listOf(chosen) + existing.filter { it != chosen }).take(RECENT_MAX)

    /**
     * The stored recent list read back as menu positions in the
     * current menu ([keys] is the stable key of each entry, in menu
     * order). Current builds store comma-separated keys; older
     * builds stored positions, and a numeric token is still read as
     * a position in this menu so the list survives the upgrade (the
     * caller rewrites it as keys — see [isLegacyRecent]). Junk
     * tokens, keys for actions that no longer exist, positions
     * outside the menu, doorway entries ([exclude] — Recent itself
     * and the A-Z finder are never recorded), and repeats are all
     * dropped.
     */
    fun parseRecentStored(
        stored: String?,
        keys: List<String>,
        exclude: Set<Int>,
    ): List<Int> =
        stored.orEmpty().split(',')
            .mapNotNull { token ->
                val trimmed = token.trim()
                trimmed.toIntOrNull() ?: keys.indexOf(trimmed).takeIf { it >= 0 }
            }
            .filter { it in keys.indices && it !in exclude }
            .distinct()
            .take(RECENT_MAX)

    /** True when [stored] still holds old-style menu positions. */
    fun isLegacyRecent(stored: String?): Boolean =
        stored.orEmpty().split(',').any { it.trim().toIntOrNull() != null }

    /** Recent positions as the stored comma-separated keys. */
    fun serializeRecent(indices: List<Int>, keys: List<String>): String =
        indices.mapNotNull { keys.getOrNull(it) }.joinToString(",")

    /**
     * Recent positions as they should be shown: identical labels
     * collapse to the newest one (while reading, several entries all
     * say "Stop reading" and any one of them stops), and positions
     * outside [labels] are dropped.
     */
    fun recentDisplay(labels: List<String>, recents: List<Int>): List<Int> =
        recents.filter { it in labels.indices }.distinctBy { labels[it] }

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

    /**
     * The menu's entries in alphabetical order, as positions in the
     * original list, for the A-Z finder: the finder entry itself
     * ([excludeIndex]) is left out so it cannot open itself, and
     * identical labels collapse to their first entry (while reading,
     * six entries all say "Stop reading" and any one of them stops).
     * Case-insensitive; ties keep menu order.
     */
    fun alphabeticalOrder(labels: List<String>, excludeIndex: Int): List<Int> =
        labels.indices
            .filter { it != excludeIndex }
            .distinctBy { labels[it] }
            .sortedWith(compareBy({ labels[it].lowercase() }, { it }))

    /**
     * Where [originalIndex] sits inside an [alphabeticalOrder], so
     * the A-Z list can open on the action chosen last. A collapsed
     * duplicate lands on the entry carrying its label; anything not
     * in the list (the finder itself, a stale position) opens at
     * the top.
     */
    fun positionFor(order: List<Int>, labels: List<String>, originalIndex: Int): Int {
        val exact = order.indexOf(originalIndex)
        if (exact >= 0) return exact
        val label = labels.getOrNull(originalIndex) ?: return 0
        val sameLabel = order.indexOfFirst { labels[it] == label }
        return if (sameLabel >= 0) sameLabel else 0
    }

    /**
     * Where a number key lands in a menu list: the next entry after
     * [current] (wrapping past the end) whose label starts with one
     * of the letters printed on that key — 2 is A-C, 3 is D-F, and
     * so on, the classic phone-keypad grouping. Pressing the same
     * key again steps to the following match, so a letter group is
     * walked one entry at a time. Null when the digit carries no
     * letters (0/1) or no entry starts with them. A [current]
     * outside the list (nothing selected yet) starts the search
     * from the top. Pure logic, JVM-tested.
     */
    fun letterJump(labels: List<String>, current: Int, digit: Int): Int? {
        val letters = when (digit) {
            2 -> "abc"
            3 -> "def"
            4 -> "ghi"
            5 -> "jkl"
            6 -> "mno"
            7 -> "pqrs"
            8 -> "tuv"
            9 -> "wxyz"
            else -> return null
        }
        if (labels.isEmpty()) return null
        val from = if (current in labels.indices) current else -1
        for (offset in 1..labels.size) {
            val index = (from + offset) % labels.size
            val first = labels[index].trimStart().firstOrNull()?.lowercaseChar()
            if (first != null && first in letters) return index
        }
        return null
    }

    /** Most matches the menu-action search lists at once. */
    const val SEARCH_MAX = 30

    /**
     * Menu entries matching a typed search, as positions in
     * [labels], for Find a menu action: the menu is past ninety
     * entries, and even the A-Z list is a long scroll when only part
     * of a name is remembered ("copy table", "read code"). Every
     * word typed must appear in the label (case and punctuation
     * ignored, so "a-z" finds the A-Z finder), the search entry
     * itself ([excludeIndex]) is left out so it cannot open itself,
     * and identical labels collapse to their first entry (the
     * "Stop reading" duplicates). Best matches first: a label
     * starting with the whole search, then labels where every word
     * starts a word of the label, then the rest; ties keep menu
     * order. A blank search matches nothing. Pure logic,
     * JVM-tested.
     */
    fun searchActions(
        labels: List<String>,
        query: String,
        excludeIndex: Int,
    ): List<Int> {
        fun words(text: String): List<String> =
            text.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val tokens = words(query)
        if (tokens.isEmpty()) return emptyList()
        val phrase = tokens.joinToString(" ")
        return labels.indices
            .filter { it != excludeIndex }
            .distinctBy { labels[it] }
            .mapNotNull { index ->
                val labelWords = words(labels[index])
                val normalized = labelWords.joinToString(" ")
                if (!tokens.all { it in normalized }) return@mapNotNull null
                val rank = when {
                    normalized.startsWith(phrase) -> 0
                    tokens.all { token ->
                        labelWords.any { it.startsWith(token) }
                    } -> 1
                    else -> 2
                }
                index to rank
            }
            .sortedWith(compareBy({ it.second }, { it.first }))
            .take(SEARCH_MAX)
            .map { it.first }
    }

    /** A Left/Right page jump, clamped at either end (never wraps). */
    fun pageJump(current: Int, direction: Int, count: Int): Int {
        if (count <= 0) return 0
        val from = sanitize(current, count)
        return (from + direction * PAGE_SIZE).coerceIn(0, count - 1)
    }
}
