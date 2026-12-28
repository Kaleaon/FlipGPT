package org.webgpt.app

/**
 * Blob downloads waiting for the page to hand their bytes back.
 * Plain Kotlin, so the rule can be checked without Android.
 *
 * One slot loses work and misnames it: a second blob download
 * started while the first is still being read in the page would
 * replace the first, whose bytes then arrive under the second
 * download's name while the second's own bytes find nothing
 * waiting and are dropped. Each download therefore waits under
 * its own id, which the in-page read carries back, so a reply
 * is matched to the download that asked for it however the
 * reads finish. The number waiting is capped because each
 * answer arrives as one whole data URL held in memory, and a
 * page must not stack those without limit on a Go-edition phone.
 */
internal class PendingBlobs<T>(private val maxWaiting: Int = MAX_WAITING) {

    private val waiting = mutableMapOf<Int, T>()

    val size: Int get() = waiting.size

    val isFull: Boolean get() = waiting.size >= maxWaiting

    /**
     * Waits [value] under [id]. False when the cap is reached or
     * the id is already waiting — the caller must not start the
     * read, and the downloads already waiting are untouched.
     */
    fun add(id: Int, value: T): Boolean {
        if (waiting.size >= maxWaiting || id in waiting) return false
        waiting[id] = value
        return true
    }

    /** The download waiting under [id], removed; null if none is. */
    fun take(id: Int): T? = waiting.remove(id)

    /** Drops every waiting download without answering it (teardown). */
    fun clear() {
        waiting.clear()
    }

    companion object {
        const val MAX_WAITING = 4
    }
}
