package org.webgpt.app

/**
 * The chat address hiding in clipboard text (pure, JVM-tested).
 *
 * Copy chat address puts this chat's address on the clipboard, and
 * Share page sends it to someone else — but nothing could open an
 * address that arrived the other way: there is no address bar to
 * paste into, and Paste into message only drops text in the box.
 * Someone sending a chat link to the phone left it stranded.
 *
 * Clipboard text is rarely just the address: a share sheet wraps
 * it in a title, a message puts words around it, markdown puts it
 * in parentheses. So this finds the first address-shaped thing in
 * the text and keeps it only if [OfflineRetry.usableChatUrl]
 * accepts it — https on the site's own host, never an /auth/
 * sign-in address with its one-time parameters, never a foreign
 * or look-alike host. A bare chatgpt.com address (no scheme, as
 * people type them in messages) is read as https; anything else
 * in the clipboard is left alone, never loaded.
 */
internal object CopiedAddress {

    /** Clipboard longer than this is a document, not an address. */
    private const val MAX_CLIPBOARD_CHARS = 100_000

    /**
     * An https address, or a bare site address not glued to a
     * longer word (so evilchatgpt.com does not match from its
     * middle). Stops at whitespace and the brackets/quotes that
     * wrap links in messages.
     */
    private val ADDRESS = Regex(
        """(?i)https://[^\s<>"']+|(?<![A-Za-z0-9@._/-])(?:www\.)?""" +
            Regex.escape(SiteConfig.HOME_HOST) + """(?:/[^\s<>"']*)?"""
    )

    /** The first usable chat address in [text], else null. */
    fun extract(text: String?): String? {
        if (text.isNullOrBlank() || text.length > MAX_CLIPBOARD_CHARS) {
            return null
        }
        for (match in ADDRESS.findAll(text)) {
            // Sentence punctuation and closing brackets belong to
            // the message around the address, not the address.
            val trimmed = match.value.trimEnd(
                '.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'',
            )
            val candidate = if (trimmed.startsWith("https://", true)) {
                trimmed
            } else {
                "https://$trimmed"
            }
            OfflineRetry.usableChatUrl(candidate)?.let { return it }
        }
        return null
    }
}
