package org.webgpt.app

/**
 * Bounds on the text a page may put in a JavaScript dialog. Plain
 * Kotlin, so the rules can be checked without Android.
 *
 * The page chooses the alert / confirm / prompt message, the prompt's
 * starting value and (through its address) the dialog title, with no
 * length limit of its own: a multi-megabyte message would be laid out
 * whole in a dialog on a Go-edition phone, freezing the very screen
 * that has to answer it. Messages are capped for display, the prompt
 * value is capped before it reaches the text box, and the title host
 * is capped so it stays a title. Control characters and the Unicode
 * direction overrides that can make dialog text read as something it
 * is not are stripped; ordinary line breaks and tabs stay.
 */
internal object JsDialogText {

    const val MAX_MESSAGE_CHARS = 2_000
    const val MAX_DEFAULT_CHARS = 10_000
    const val MAX_TITLE_CHARS = 100

    /** The message as shown: cleaned, and capped with an ellipsis. */
    fun message(raw: String?): String {
        val clean = stripUnsafe(raw.orEmpty())
        if (clean.length <= MAX_MESSAGE_CHARS) return clean
        return clean.take(cutBeforeSurrogate(clean, MAX_MESSAGE_CHARS)).trimEnd() + "…"
    }

    /**
     * The prompt's starting value. Capped without an ellipsis: this
     * text is handed back to the page if the user accepts it, so it
     * must stay the page's own text, only shorter past the cap.
     */
    fun promptDefault(raw: String?): String {
        val value = raw.orEmpty()
        if (value.length <= MAX_DEFAULT_CHARS) return value
        return value.take(cutBeforeSurrogate(value, MAX_DEFAULT_CHARS))
    }

    /** The dialog title: the page's host, or [fallback] when unusable. */
    fun title(host: String?, fallback: String): String {
        val clean = stripUnsafe(host.orEmpty()).trim()
        if (clean.isEmpty()) return fallback
        if (clean.length <= MAX_TITLE_CHARS) return clean
        return clean.take(cutBeforeSurrogate(clean, MAX_TITLE_CHARS)).trimEnd() + "…"
    }

    /** [limit], moved back one when it would split a surrogate pair. */
    private fun cutBeforeSurrogate(text: String, limit: Int): Int =
        if (limit in 1 until text.length &&
            Character.isHighSurrogate(text[limit - 1]) &&
            Character.isLowSurrogate(text[limit])
        ) {
            limit - 1
        } else {
            limit
        }

    private fun stripUnsafe(text: String): String {
        if (text.none(::isUnsafe)) return text
        return text.filterNot(::isUnsafe)
    }

    private fun isUnsafe(c: Char): Boolean =
        (c < ' ' && c != '\n' && c != '\t') ||
            c == '\u007F' ||
            c in '\u202A'..'\u202E' ||
            c in '\u2066'..'\u2069'
}
