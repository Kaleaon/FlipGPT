package org.webgpt.app

/**
 * Paste-from-clipboard decisions, kept pure for JVM tests. A keypad
 * phone has no long-press paste menu, so the left-softkey menu carries
 * Paste: it inserts the clipboard into the composer (or the sign-in
 * box) through the same JS insert the multi-tap bridge uses. Shared
 * text lands on the clipboard, and Copy last reply puts a reply
 * there — without this, neither could ever get back into the page.
 */
internal object PasteText {

    enum class Action { EMPTY, PASTE, CONFIRM, TOO_LARGE }

    /**
     * Above this, ask first: an accidental paste of a whole copied
     * reply into a draft is painful to undo one Delete at a time.
     */
    const val CONFIRM_ABOVE_CHARS = 500

    /**
     * Hard cap for one JS insert. Beyond this the clipboard is refused
     * whole rather than silently truncated.
     */
    const val MAX_CHARS = 100_000

    fun action(text: String?): Action = when {
        text.isNullOrBlank() -> Action.EMPTY
        text.length > MAX_CHARS -> Action.TOO_LARGE
        text.length > CONFIRM_ABOVE_CHARS -> Action.CONFIRM
        else -> Action.PASTE
    }
}
