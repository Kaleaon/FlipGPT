package org.webgpt.app

/**
 * Whether text shared into FlipGPT may land on the clipboard, kept
 * pure for JVM tests.
 *
 * Shared text reaches the composer only through Paste into message,
 * which refuses anything over [PasteText.MAX_CHARS] whole — so
 * copying a longer share to the clipboard stranded it there: the
 * paste it was copied for could never happen, the clipboard the
 * user already had was overwritten, and a large enough share could
 * fail the clipboard hand-off itself without a word. A blank share
 * likewise replaced a useful clipboard with nothing. Both are
 * refused whole here, before the clipboard is touched, never
 * silently truncated.
 */
internal object SharedText {

    enum class Action { EMPTY, TOO_LARGE, COPY }

    fun action(text: String?): Action = when {
        text.isNullOrBlank() -> Action.EMPTY
        text.length > PasteText.MAX_CHARS -> Action.TOO_LARGE
        else -> Action.COPY
    }
}
