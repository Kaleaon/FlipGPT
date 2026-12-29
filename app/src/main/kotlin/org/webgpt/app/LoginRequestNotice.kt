package org.webgpt.app

import android.os.SystemClock

/**
 * A page asking FlipGPT to sign the user in automatically with
 * an account on the phone, answered the same way in the main
 * view and in popups: no account is used, and the user is told
 * it asked.
 *
 * Neither WebView client used to override onReceivedLoginRequest,
 * so the platform default did nothing at all and sign-in simply
 * sat there — on a keypad that reads as the page being stuck.
 * Signing in with a phone account would be a bigger decision
 * (which account, remembered per site, a picker that must work
 * without touch); until that is taken deliberately, the honest
 * answer is an explained no pointing at the page's own sign-in.
 * There is no handler to answer, so nothing can hang: only the
 * toast is throttled (LoginRequestGate), so a page asking in a
 * loop cannot keep it on screen. The account and arguments the
 * page supplied are never read, shown or stored — the site is
 * named from the page address instead, which the page cannot
 * dress up as somebody else.
 */
internal object LoginRequestNotice {

    private val gate = LoginRequestGate()

    fun handle(activity: MainActivity, viewUrl: String?, realm: String?) {
        val host = RedirectLoopGate.hostFromUrl(viewUrl)
        if (gate.shouldTell(host, realm, SystemClock.elapsedRealtime())) {
            activity.longToast(
                if (host != null) {
                    activity.getString(R.string.login_request_host, host)
                } else {
                    activity.getString(R.string.login_request)
                },
            )
        }
    }
}
