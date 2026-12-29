package org.webgpt.app

import android.os.SystemClock

/**
 * A page asking FlipGPT to close its main window, answered
 * with an explained no: the window stays open and the user is
 * told it asked.
 *
 * The main WebView's client used to leave onCloseWindow to
 * the platform default, which does nothing at all, so a page
 * that called window.close() — a finished sign-in or export
 * page saying it may be closed — simply sat there, and on a
 * keypad that reads as the page being stuck. Closing the main
 * window on a page's say-so would take the chat, and any
 * unsent draft, with it; leaving is the user's call, through
 * Back or the menu. Popups are different: a popup asking to
 * close itself is closed, in PopupManager. There is no
 * handler to answer here, so nothing can hang: only the toast
 * is throttled (CloseWindowGate), so a page asking in a loop
 * cannot keep it on screen. The site is named from the page
 * address, which the page cannot dress up as somebody else.
 */
internal object CloseWindowNotice {

    private val gate = CloseWindowGate()

    fun handle(activity: MainActivity, viewUrl: String?) {
        val host = RedirectLoopGate.hostFromUrl(viewUrl)
        if (gate.shouldTell(host, SystemClock.elapsedRealtime())) {
            activity.longToast(
                if (host != null) {
                    activity.getString(R.string.close_window_host, host)
                } else {
                    activity.getString(R.string.close_window)
                },
            )
        }
    }
}
