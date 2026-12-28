package org.webgpt.app

/**
 * One self-update download at a time. Plain Kotlin, so the rule
 * can be checked without Android; every method locks, because a
 * download starts on the UI thread and finishes on its worker.
 *
 * Settings guards its own button with a per-activity busy flag,
 * but that flag dies with the activity: backing out of Settings
 * mid-download and reopening it gave a fresh flag, so a second
 * download could start while the first was still running. Both
 * clear the same cache folder and write the same .part file, so
 * they deleted and overwrote each other's bytes — whichever
 * finished, the file it verified was not necessarily the file
 * it downloaded. The flight lives here instead, beside the
 * download itself, and a newcomer is refused until the running
 * download finishes.
 */
internal class UpdateFlight {

    private val lock = Any()
    private var generation = 0L
    private var busy = false

    /**
     * Starts a download; returns its token, or null when one is
     * already running and this one must not start.
     */
    fun tryBegin(): Long? = synchronized(lock) {
        if (busy) {
            null
        } else {
            busy = true
            ++generation
        }
    }

    /**
     * Ends the download holding [token]. A stale token (an old
     * download finishing after a newer one started) releases
     * nothing, so it cannot free the newer download's slot.
     */
    fun finish(token: Long) {
        synchronized(lock) {
            if (busy && token == generation) busy = false
        }
    }
}
