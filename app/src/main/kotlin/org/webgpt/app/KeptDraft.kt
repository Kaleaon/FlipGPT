package org.webgpt.app

/**
 * Kept-draft decisions, kept pure for JVM tests. Copy/Cut typed text
 * put a draft on the clipboard, but anything else copied afterwards
 * silently replaces it, and the clipboard does not survive a reboot.
 * Kept draft is the explicit alternative: the user chooses Keep, the
 * text is stored in FlipGPT's own preferences (never a password box —
 * the page helper refuses those before this is reached), and Restore
 * puts it back into the message box in this or another chat, across
 * relaunches, until the user discards or replaces it. Nothing is kept
 * automatically.
 */
internal object KeptDraft {

    enum class Choice { KEEP, RESTORE, DISCARD }

    enum class KeepAction { EMPTY, TOO_LARGE, SAME, CONFIRM_OVERWRITE, KEEP }

    /** Same hard cap as the page helper's draft read; refused whole. */
    const val MAX_CHARS = 100_000

    /** Restore/Discard only exist once something is actually kept. */
    fun choices(kept: String?): List<Choice> =
        if (kept.isNullOrBlank()) {
            listOf(Choice.KEEP)
        } else {
            listOf(Choice.KEEP, Choice.RESTORE, Choice.DISCARD)
        }

    fun keepAction(current: String?, kept: String?): KeepAction = when {
        current.isNullOrBlank() -> KeepAction.EMPTY
        current.length > MAX_CHARS -> KeepAction.TOO_LARGE
        current == kept -> KeepAction.SAME
        !kept.isNullOrBlank() -> KeepAction.CONFIRM_OVERWRITE
        else -> KeepAction.KEEP
    }
}
