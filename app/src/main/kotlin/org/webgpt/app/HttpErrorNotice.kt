package org.webgpt.app

import android.os.SystemClock
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse

/**
 * A page load the site itself answered with an HTTP error,
 * explained the same way in the main view and in popups.
 *
 * Neither WebView client used to override onReceivedHttpError, so
 * the server's bare error page (or a blank one) was all the user
 * got — on a keypad the link just looks dead, and a sign-in
 * window failing this way bounces for no reason. The server's
 * page is left exactly as sent; only a toast is added, throttled
 * per host and status (HttpErrorGate), naming the site and the
 * code so "the page is gone" and "the site is down" do not look
 * the same. Main frame only, and 401/407 stay with the HTTP
 * sign-in dialog that already answers them.
 */
internal object HttpErrorNotice {

    private val gate = HttpErrorGate()

    /** Explain [errorResponse] for [request], if it is worth it. */
    fun handle(
        activity: MainActivity,
        request: WebResourceRequest?,
        errorResponse: WebResourceResponse?,
    ) {
        val status = errorResponse?.statusCode ?: return
        val host = RedirectLoopGate.hostFromUrl(request?.url?.toString())
        val kind = gate.shouldTell(
            status,
            request?.isForMainFrame == true,
            host,
            SystemClock.elapsedRealtime(),
        ) ?: return
        val res = when (kind) {
            HttpErrorGate.Kind.NOT_FOUND -> R.string.http_error_not_found
            HttpErrorGate.Kind.REFUSED -> R.string.http_error_refused
            HttpErrorGate.Kind.GONE -> R.string.http_error_gone
            HttpErrorGate.Kind.TOO_MANY -> R.string.http_error_too_many
            HttpErrorGate.Kind.SERVER -> R.string.http_error_server
            HttpErrorGate.Kind.OTHER -> R.string.http_error_other
        }
        activity.longToast(
            if (host != null) {
                activity.getString(res, host, status)
            } else {
                activity.getString(R.string.http_error_unnamed, status)
            },
        )
    }
}
