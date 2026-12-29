package org.webgpt.app

/**
 * Pairing for the WebView JavaScript-timer pause. Plain Kotlin,
 * so the rule can be checked without Android.
 *
 * Pausing each WebView (WebView.onPause) stops its layout and
 * animation, but not JavaScript timers: those keep firing for
 * every WebView in the process until pauseTimers() is called,
 * and only resumeTimers() restarts them. On a low-memory Go
 * phone that means the page's intervals — and FlipGPT's own
 * focus guard, which ticks twice a second — keep waking the
 * CPU while the app sits in the background.
 *
 * The platform calls are global, not per-view, so they must be
 * made exactly once per background/foreground round trip:
 * pausing twice is wasted work, and resuming when nothing was
 * paused (the first onResume after launch) must not restart
 * timers some other path deliberately stopped. This tracker
 * answers whether the caller should make the platform call.
 */
internal class PageTimers {

    private var paused = false

    /** True once, when the activity leaves the foreground. */
    fun pause(): Boolean {
        if (paused) return false
        paused = true
        return true
    }

    /** True once, when the activity returns after a pause. */
    fun resume(): Boolean {
        if (!paused) return false
        paused = false
        return true
    }
}
