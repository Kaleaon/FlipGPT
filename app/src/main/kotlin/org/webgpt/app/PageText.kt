package org.webgpt.app

/**
 * Whether text handed over by the page may leave through the
 * clipboard or a share intent, kept pure for JVM tests.
 *
 * The page decides what its copy and share buttons pass to the
 * bridge, and nothing bounded it: a multi-megabyte copy overwrote
 * the clipboard the user already had (or failed the clipboard
 * hand-off silently while the site showed its own "Copied!"), and
 * a share that large cannot cross to another app in an intent at
 * all. The app's own copy and share actions already cap what they
 * take at [PasteText.MAX_CHARS]; page text gets the same ceiling
 * and is refused whole, never silently truncated. A blank copy
 * likewise leaves the existing clipboard alone.
 */
internal object PageText {

    enum class Copy { EMPTY, TOO_LARGE, COPY }

    enum class Share { EMPTY, TOO_LARGE, SHARE }

    fun copyAction(text: String?): Copy = when {
        text.isNullOrBlank() -> Copy.EMPTY
        text.length > PasteText.MAX_CHARS -> Copy.TOO_LARGE
        else -> Copy.COPY
    }

    /** Characters the joined share message would carry. */
    fun shareChars(text: String?, url: String?): Long {
        val parts = listOfNotNull(
            text?.takeIf { it.isNotEmpty() },
            url?.takeIf { it.isNotEmpty() },
        )
        if (parts.isEmpty()) return 0L
        // One newline joins the two parts when both are present.
        return parts.sumOf { it.length.toLong() } + (parts.size - 1)
    }

    fun shareAction(text: String?, url: String?): Share = when {
        shareChars(text, url) == 0L -> Share.EMPTY
        shareChars(text, url) > PasteText.MAX_CHARS -> Share.TOO_LARGE
        else -> Share.SHARE
    }

    /**
     * The note riding along with a shared file, or null when there
     * is none worth sending. The file is the payload, so a title
     * past the same ceiling is dropped rather than refusing the
     * whole share over its caption.
     */
    fun shareTitle(title: String?): String? =
        title?.takeIf { it.isNotEmpty() && it.length <= PasteText.MAX_CHARS }
}
