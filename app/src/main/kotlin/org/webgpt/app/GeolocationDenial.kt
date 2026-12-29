package org.webgpt.app

import android.os.SystemClock
import android.webkit.GeolocationPermissions

/**
 * A page asking for the phone's location, answered the same way in
 * the main view and in popups: no, every time, and not retained —
 * the next ask gets the same answer rather than a remembered one.
 *
 * Neither chrome client used to override the prompt, so the answer
 * was whatever the WebView default happened to be and nothing was
 * said either way. FlipGPT declares no location permission, so
 * sharing is not on offer; whether it ever should be is the user's
 * privacy call, not a silent default. The denial itself is
 * unconditional; only the toast is throttled (GeolocationGate), so
 * a page retrying in a loop cannot keep it on screen.
 */
internal object GeolocationDenial {

    private val gate = GeolocationGate()

    fun handle(
        activity: MainActivity,
        origin: String?,
        callback: GeolocationPermissions.Callback?,
    ) {
        // Answer first and unconditionally, even if the toast below
        // is throttled away: a prompt left unanswered leaves the
        // page waiting on a decision that is never coming.
        callback?.invoke(origin, false, false)
        if (gate.shouldTell(SystemClock.elapsedRealtime())) {
            activity.longToast(
                activity.getString(R.string.geolocation_denied),
            )
        }
    }
}
