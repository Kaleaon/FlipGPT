package org.webgpt.app

/**
 * Whether a page asking for focus (window.focus(), reported
 * through WebChromeClient.onRequestFocus) may actually take
 * Android focus. Plain Kotlin, so the rule can be checked
 * without Android.
 *
 * On a keypad phone focus is where the keys go, so a page
 * that asks for it and is the window on screen should get
 * it — the platform default does nothing, and keys can end
 * up going nowhere. But only the window on screen may take
 * it: the main page behind a sign-in popup, or a covered
 * popup, asking must not pull the keys away from the window
 * the user is looking at. A detached view has nothing to
 * focus, a finishing activity is going away, and while a
 * fullscreen video is up the page behind it stays put.
 */
internal object PageFocusGate {

    fun mayTakeFocus(
        isWindowOnScreen: Boolean,
        isAttached: Boolean,
        activityGone: Boolean,
        fullscreenUp: Boolean,
    ): Boolean =
        isWindowOnScreen && isAttached && !activityGone && !fullscreenUp
}
