package org.webgpt.app

/**
 * Filenames for "Save chat as text file", "Save message as
 * text file", "Save section as text file", "Save code block as
 * text file", "Save table as text file", "Save list as text
 * file", "Save quote as text file", "Save paragraph as text
 * file", "Save formula as text file", "Save heading as
 * text file", "Save highlighted link as text file",
 * "Save typed text as text file" and "Save chat address as
 * text file", kept
 * pure for
 * JVM tests.
 * Share chat as text hands the conversation to another app; saving
 * keeps a plain-text copy in the Download folder for offline reading
 * or moving off the phone later. The page title (the chat's name)
 * goes in the filename when the page provides a usable one, so a
 * folder of saved chats stays tellable apart on a keypad file list.
 */
internal object ChatSave {

    /** Long titles are cut so the date stamp always survives. */
    const val MAX_TITLE_CHARS = 48

    /**
     * [stamp] is a pre-formatted local timestamp (yyyyMMdd-HHmmss)
     * from the caller, so this stays free of clocks and timezones.
     */
    fun fileName(title: String?, stamp: String): String =
        named("chat", title, stamp)

    /**
     * One saved message, named apart from a whole saved chat so the
     * two never blur together in a Download listing.
     */
    fun messageFileName(title: String?, stamp: String): String =
        named("message", title, stamp)

    /**
     * One saved section, named apart from a whole saved chat or
     * message; [title] is the section heading when the caller has
     * one, else the chat title.
     */
    fun sectionFileName(title: String?, stamp: String): String =
        named("section", title, stamp)

    /**
     * One saved code block, named apart from a whole saved chat,
     * message or section; [title] is the chat title.
     */
    fun codeFileName(title: String?, stamp: String): String =
        named("code", title, stamp)

    /**
     * One saved table, named apart from a whole saved chat,
     * message, section or code block; [title] is the chat title.
     */
    fun tableFileName(title: String?, stamp: String): String =
        named("table", title, stamp)

    /**
     * One saved list, named apart from a whole saved chat,
     * message, section, code block or table; [title] is the
     * chat title.
     */
    fun listFileName(title: String?, stamp: String): String =
        named("list", title, stamp)

    /**
     * One saved quote, named apart from a whole saved chat,
     * message, section, code block, table or list; [title] is
     * the chat title.
     */
    fun quoteFileName(title: String?, stamp: String): String =
        named("quote", title, stamp)

    /**
     * One saved paragraph, named apart from a whole saved chat,
     * message, section, code block, table, list or quote;
     * [title] is the chat title.
     */
    fun paragraphFileName(title: String?, stamp: String): String =
        named("paragraph", title, stamp)

    /**
     * One saved formula, named apart from a whole saved chat,
     * message, section, code block, table, list, quote or
     * paragraph; [title] is the chat title.
     */
    fun formulaFileName(title: String?, stamp: String): String =
        named("formula", title, stamp)

    /**
     * One saved heading, named apart from a whole saved chat,
     * message, section, code block, table, list, quote,
     * paragraph or formula; [title] is the heading itself.
     */
    fun headingFileName(title: String?, stamp: String): String =
        named("heading", title, stamp)

    /**
     * One saved link address, named apart from every other save;
     * [title] is the address itself, sanitized and capped by
     * [named] so the file stays tellable apart in Download.
     */
    fun linkFileName(title: String?, stamp: String): String =
        named("link", title, stamp)

    /**
     * One saved unsent draft, named apart from every other save;
     * [title] is the chat title, never the draft text itself, so
     * the filename does not leak what was typed.
     */
    fun draftFileName(title: String?, stamp: String): String =
        named("draft", title, stamp)

    /**
     * One saved chat address, named apart from every other
     * save; [title] is the chat title, never the address
     * itself, so the filename does not carry the chat id.
     */
    fun addressFileName(title: String?, stamp: String): String =
        named("address", title, stamp)

    private fun named(kind: String, title: String?, stamp: String): String {
        val clean = title.orEmpty()
            .map { ch ->
                when {
                    ch.isLetterOrDigit() || ch == '-' || ch == '_' -> ch
                    ch.isWhitespace() -> ' '
                    else -> ' '
                }
            }
            .joinToString("")
            .replace(Regex(" +"), " ")
            .trim()
            .trim('-', '_', '.', ' ')
            .take(MAX_TITLE_CHARS)
            .trimEnd('-', '_', '.', ' ')
        // A generic page title names no chat; skip it rather than
        // filing every save under the product name twice.
        val usable = clean.takeIf {
            it.isNotEmpty() && !it.equals("ChatGPT", ignoreCase = true) &&
                !it.equals("FlipGPT", ignoreCase = true)
        }
        return if (usable == null) {
            "flipgpt-$kind-$stamp.txt"
        } else {
            "flipgpt-$kind-$usable-$stamp.txt"
        }
    }
}
