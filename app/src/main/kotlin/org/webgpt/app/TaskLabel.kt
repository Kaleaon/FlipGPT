package org.webgpt.app

import java.util.Locale

/**
 * The label FlipGPT's task carries in Recents, built from the
 * main page's title. Plain Kotlin, so the rule can be checked
 * without Android.
 *
 * Without this the task is always just the app name, so on a
 * keypad phone — where switching back means stepping through
 * Recents — every chat looks the same and the one wanted is a
 * guess. The main page's title is the chat's name, so the
 * label becomes "<chat> — FlipGPT"; a sign-in popup's title
 * never reaches here, so it cannot rename the task.
 *
 * The title is page-supplied text, so it is tidied before it
 * is shown anywhere: control characters dropped, runs of
 * whitespace folded to one space, a trailing site suffix the
 * page adds itself ("… | ChatGPT") removed so it is not said
 * twice, and the whole label capped so a runaway title cannot
 * push the app name off a small screen. A blank or generic
 * title (the home page is just "ChatGPT") falls back to the
 * app name alone rather than leaving a previous chat's name
 * standing.
 */
internal object TaskLabel {

    const val MAX_LABEL_CHARS = 80

    private const val SEPARATOR = " — "

    // Site names the page may append to its own title.
    private val SITE_SUFFIXES = listOf("chatgpt", "flipgpt")

    fun labelFor(pageTitle: String?, appName: String): String {
        val app = tidy(appName).ifEmpty { "FlipGPT" }
        var title = tidy(pageTitle.orEmpty())
        title = stripSiteSuffix(title)
        if (title.isEmpty() ||
            title.equals(app, ignoreCase = true) ||
            SITE_SUFFIXES.any { title.equals(it, ignoreCase = true) }
        ) {
            return app
        }
        val suffix = SEPARATOR + app
        val room = MAX_LABEL_CHARS - suffix.length
        if (title.length > room) {
            // Keep the app name whole; the chat name gives way,
            // marked so a cut title does not read as complete.
            // A cut landing inside a surrogate pair (an emoji at
            // the boundary) drops the dangling half instead of
            // showing a broken character.
            var cut = title.take((room - 1).coerceAtLeast(0)).trimEnd()
            if (cut.isNotEmpty() && cut.last().isHighSurrogate()) {
                cut = cut.dropLast(1).trimEnd()
            }
            title = cut + "…"
        }
        return title + suffix
    }

    /** Drops control characters and folds whitespace runs. */
    private fun tidy(text: String): String {
        val out = StringBuilder(text.length)
        var pendingSpace = false
        for (ch in text) {
            when {
                ch.isWhitespace() -> pendingSpace = out.isNotEmpty()
                ch.isISOControl() -> Unit
                else -> {
                    if (pendingSpace) {
                        out.append(' ')
                        pendingSpace = false
                    }
                    out.append(ch)
                }
            }
        }
        return out.toString()
    }

    /**
     * Removes one trailing " | ChatGPT" / " - ChatGPT" style
     * suffix, however the page capitalised it. Only a suffix
     * behind a separator goes: a chat actually named e.g.
     * "Notes on ChatGPT" keeps its name whole.
     */
    private fun stripSiteSuffix(title: String): String {
        val lower = title.lowercase(Locale.ROOT)
        for (site in SITE_SUFFIXES) {
            if (!lower.endsWith(site)) continue
            val head = title.dropLast(site.length).trimEnd()
            if (head.isEmpty()) return title
            val last = head.last()
            if (last == '|' || last == '-' || last == '—' || last == '–') {
                return head.dropLast(1).trimEnd()
            }
        }
        return title
    }
}
