package org.webgpt.app

import android.os.Message
import android.os.SystemClock

/**
 * A page bouncing itself between addresses until the WebView gives
 * up, answered the same way in the main view and in popups: the
 * load stops, and the user is told why.
 *
 * Neither WebView client used to override onTooManyRedirects, so
 * the platform default cancelled the load silently and the page
 * simply never arrived — on a keypad that reads as the link doing
 * nothing, and a sign-in window bouncing for no reason. Continuing
 * is never offered: the loop is the site's, and sending the load
 * around again only spends the phone's battery proving it. The
 * cancellation itself is unconditional; only the toast is
 * throttled (RedirectLoopGate), so a site looping on every retry
 * cannot keep it on screen.
 */
internal object RedirectLoopNotice {

    private val gate = RedirectLoopGate()

    /**
     * Stop the looping load and say so. [url] is the address the
     * view last showed, used only to name the site. [onStopped]
     * lets the main view take its loading overlay down, since a
     * cancelled first load may never finish to hide it.
     */
    fun handle(
        activity: MainActivity,
        url: String?,
        cancelMsg: Message?,
        onStopped: () -> Unit = {},
    ) {
        // Cancel first and unconditionally, even if the toast
        // below is throttled away: one of the two messages must
        // be sent or the load is left waiting on a decision that
        // is never coming.
        cancelMsg?.sendToTarget()
        onStopped()
        val host = RedirectLoopGate.hostFromUrl(url)
        if (gate.shouldTell(host, SystemClock.elapsedRealtime())) {
            activity.longToast(
                if (host != null) {
                    activity.getString(R.string.redirect_loop_host, host)
                } else {
                    activity.getString(R.string.redirect_loop)
                },
            )
        }
    }
}
