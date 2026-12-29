package org.webgpt.app

/**
 * Hide-chat-in-screenshots decision, kept pure so it can be
 * JVM-tested without a window.
 *
 * When the user turns it on, the window gets FLAG_SECURE:
 * screenshots and screen recording are blocked and the
 * recent-apps thumbnail is blank, so a chat left open does
 * not leak into either. Off by default, because screenshots
 * are how bug reports get made on a keypad phone.
 */
object ScreenPrivacy {

    enum class Action { SET, CLEAR, NONE }

    /** What to do to the window flag, given the choice and the flag now. */
    fun action(enabled: Boolean, currentlySecure: Boolean): Action = when {
        enabled && !currentlySecure -> Action.SET
        !enabled && currentlySecure -> Action.CLEAR
        else -> Action.NONE
    }

    /**
     * The resume snapshot is a picture of the chat held in
     * memory to mask a repaint flash. With privacy on it is
     * not taken at all: the window background colors still
     * mask the flash, and no copy of the chat is kept.
     */
    fun shouldCaptureSnapshot(enabled: Boolean): Boolean = !enabled
}
