package org.webgpt.app

/**
 * Whether a new file-chooser request may start.
 *
 * There is one system picker (and one camera-permission prompt) for
 * the main page and every popup together. A second request arriving
 * while the first is still open — a popup's attach beside the main
 * page's, a page re-triggering its input — used to cancel the first,
 * overwrite its plan and camera placeholder, and stack a second
 * picker whose result answered the wrong request. Now the request
 * already in flight keeps the picker and the newcomer is refused
 * (answered as cancelled, so its input resets and can be retried).
 *
 * The one escape: a request pending far longer than any picker
 * session is treated as abandoned — its result is never coming, and
 * refusing every later attach until the app restarts would be worse
 * than replacing it.
 */
internal object ChooserGate {

    enum class Decision { START, REFUSE_BUSY, REPLACE_STALE }

    /** Longer than a real picker session; only a lost result stays pending this long. */
    const val STALE_MS = 15 * 60_000L

    /**
     * @param busySinceMs elapsedRealtime when the pending request
     * started, or null when no chooser is in flight.
     */
    fun decide(busySinceMs: Long?, nowMs: Long): Decision = when {
        busySinceMs == null -> Decision.START
        nowMs - busySinceMs >= STALE_MS -> Decision.REPLACE_STALE
        else -> Decision.REFUSE_BUSY
    }
}
