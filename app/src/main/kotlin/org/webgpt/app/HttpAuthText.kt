package org.webgpt.app

/**
 * Bounds on the server-supplied text in an HTTP sign-in prompt.
 * Plain Kotlin, so the rules can be checked without Android.
 *
 * The realm is chosen by the server asking for a username and
 * password, with no length limit of its own. It is shown so the
 * user can tell what is asking, but capped and cleaned first: a
 * huge or direction-spoofed realm must not freeze or mislead the
 * very dialog that decides whether credentials are sent.
 */
internal object HttpAuthText {

    const val MAX_REALM_CHARS = 120

    /** The realm as shown, or empty when the server sent nothing usable. */
    fun realm(raw: String?): String {
        val clean = stripUnsafe(raw.orEmpty()).trim()
        if (clean.length <= MAX_REALM_CHARS) return clean
        return clean.take(cutBeforeSurrogate(clean, MAX_REALM_CHARS)).trimEnd() + "…"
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

    private fun stripUnsafe(text: String): String =
        text.filterNot { c ->
            c < ' ' || c == '\u007F' ||
                c in '\u202A'..'\u202E' ||
                c in '\u2066'..'\u2069'
        }
}
