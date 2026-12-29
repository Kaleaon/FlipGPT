package org.webgpt.app

/**
 * Whether to tell the user a page just asked for their location.
 * Plain Kotlin, so the rule can be checked without Android.
 *
 * FlipGPT holds no location permission and never shares location
 * (see GeolocationDenial), but a page can still ask, and can ask
 * again on every retry or reload. The first ask is worth a toast —
 * otherwise the page just looks broken when its location feature
 * does nothing — repeats inside a minute are not, whichever origin
 * they come from: the user has already been told, and a page
 * cycling origins must not be able to keep the toast up.
 */
internal class GeolocationGate(
    private val cooldownMs: Long = COOLDOWN_MS,
) {

    private var lastToldAtMs: Long? = null

    /**
     * True when the denial may be announced at [nowMs]; recording
     * that it was is part of asking, so a burst of asks behind the
     * first stays quiet. A clock reading earlier than the last one
     * (the elapsed clock does not run backwards, but a test or a
     * reboot edge might present one) counts as inside the cooldown
     * rather than a fresh chance to nag.
     */
    fun shouldTell(nowMs: Long): Boolean {
        val last = lastToldAtMs
        if (last != null && nowMs - last < cooldownMs) return false
        lastToldAtMs = nowMs
        return true
    }

    companion object {
        const val COOLDOWN_MS = 60_000L
    }
}
