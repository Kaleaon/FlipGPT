package org.webgpt.app

/**
 * Bookmarked chats kept inside FlipGPT (pure, JVM-tested).
 *
 * Finding a chat again meant opening the drawer and stepping
 * through the whole history, or searching by name every time.
 * A bookmark pins the chats that matter to a short list in the
 * menu, kept in FlipGPT's own preferences across relaunches.
 *
 * Only a usable chat address is ever stored (OfflineRetry's
 * rule: https on the site host, never an /auth/ sign-in
 * address), so a stored entry can never replay one-time
 * sign-in parameters or point at another site. Titles are
 * flattened to one line and capped; the page's generic titles
 * become a plain label instead of a list of identical entries.
 * Storage is one "title<TAB>url" line per bookmark, newest
 * first; parsing drops anything that no longer qualifies.
 */
internal object ChatBookmarks {

    data class Entry(val title: String, val url: String)

    enum class AddResult { ADDED, ALREADY, FULL, UNUSABLE }

    const val MAX_BOOKMARKS = 30
    const val MAX_TITLE_CHARS = 80
    const val FALLBACK_TITLE = "Bookmarked chat"

    private val GENERIC_TITLES = setOf("chatgpt", "flipgpt", "new chat")

    fun sanitizeTitle(raw: String?): String {
        val flat = raw.orEmpty()
            .replace(Regex("[\\s\\p{Cc}]+"), " ")
            .trim()
        if (flat.isEmpty() || flat.lowercase() in GENERIC_TITLES) {
            return FALLBACK_TITLE
        }
        return if (flat.length <= MAX_TITLE_CHARS) {
            flat
        } else {
            flat.take(MAX_TITLE_CHARS).trimEnd() + "…"
        }
    }

    /** [entries] with this chat pinned at the front, or why not. */
    fun add(
        entries: List<Entry>,
        title: String?,
        url: String?,
    ): Pair<AddResult, List<Entry>> {
        val usable = OfflineRetry.usableChatUrl(url)
            ?: return AddResult.UNUSABLE to entries
        if (entries.any { it.url == usable }) {
            return AddResult.ALREADY to entries
        }
        if (entries.size >= MAX_BOOKMARKS) {
            return AddResult.FULL to entries
        }
        return AddResult.ADDED to
            (listOf(Entry(sanitizeTitle(title), usable)) + entries)
    }

    /** The bookmark for the chat at [url], if it is pinned. */
    fun find(entries: List<Entry>, url: String?): Entry? {
        val usable = OfflineRetry.usableChatUrl(url) ?: return null
        return entries.firstOrNull { it.url == usable }
    }

    fun remove(entries: List<Entry>, url: String): List<Entry> =
        entries.filterNot { it.url == url }

    /**
     * [entries] with the bookmark at [url] retitled, order kept —
     * a title captured when the chat was pinned goes stale when
     * the chat is renamed, and a generic page title leaves every
     * such pin reading the same. Null when that chat is not
     * pinned; the new title is flattened and capped like a pin's.
     */
    fun rename(
        entries: List<Entry>,
        url: String,
        newTitle: String?,
    ): Pair<Entry, List<Entry>>? {
        val current = entries.firstOrNull { it.url == url } ?: return null
        val renamed = current.copy(title = sanitizeTitle(newTitle))
        return renamed to entries.map {
            if (it.url == url) renamed else it
        }
    }

    fun serialize(entries: List<Entry>): String =
        entries.joinToString("\n") { "${it.title}\t${it.url}" }

    fun parse(stored: String?): List<Entry> {
        if (stored.isNullOrBlank()) return emptyList()
        val seen = mutableSetOf<String>()
        return stored.lineSequence().mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) return@mapNotNull null
            val url = OfflineRetry.usableChatUrl(line.substring(tab + 1))
                ?: return@mapNotNull null
            if (!seen.add(url)) return@mapNotNull null
            Entry(sanitizeTitle(line.substring(0, tab)), url)
        }.take(MAX_BOOKMARKS).toList()
    }
}
