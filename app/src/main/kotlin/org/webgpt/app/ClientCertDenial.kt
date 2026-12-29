package org.webgpt.app

import android.os.SystemClock
import android.webkit.ClientCertRequest

/**
 * A server asking the phone to prove who the user is with a client
 * certificate, answered the same way in the main view and in
 * popups: no certificate is sent, and the user is told it asked.
 *
 * Neither WebView client used to override the request, so the
 * platform default cancelled it silently and the page simply
 * failed — on a keypad that reads as the link doing nothing.
 * Offering a certificate from the system key store is a bigger
 * decision (which certificate, remembered per host, a picker that
 * must work without touch); until that is taken deliberately, the
 * honest answer is an explained no. The cancellation itself is
 * unconditional; only the toast is throttled (ClientCertGate), so
 * a server retrying in a loop cannot keep it on screen.
 */
internal object ClientCertDenial {

    private val gate = ClientCertGate()

    fun handle(activity: MainActivity, request: ClientCertRequest?) {
        // Cancel first and unconditionally, even if the toast below
        // is throttled away: a request left unanswered leaves the
        // connection waiting on a decision that is never coming.
        request?.cancel()
        val host = ClientCertGate.displayHost(request?.host)
        if (gate.shouldTell(host, SystemClock.elapsedRealtime())) {
            activity.longToast(
                if (host != null) {
                    activity.getString(R.string.client_cert_denied_host, host)
                } else {
                    activity.getString(R.string.client_cert_denied)
                },
            )
        }
    }
}
