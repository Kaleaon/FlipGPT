package org.webgpt.app

import java.util.Locale

/**
 * Whether to tell the user a page just asked FlipGPT to close
 * its main window. Plain Kotlin, so the rule can be checked
 * without Android.
 *
 * FlipGPT never closes the main window on a page's say-so (see
 * CloseWindowNotice), but a page can ask again on every retry
 * or reload. The first ask from a host is worth a toast —
 * otherwise a page that thinks it has closed just looks stuck
 * — repeats inside a minute are not. A different host is a
 * different fact, so it gets its own announcement; the
 * remembered hosts are capped so a page cycling hostnames
 * cannot grow the map without bound (the oldest announcement
 * is forgotten first, which only risks one extra toast).
 */
internal class CloseWindowGate(
    private val cooldownMs: Long = COOLDOWN_MS,
    private val maxHosts: Int = MAX_HOSTS,
) {

    // Insertion-ordered: the first entry is the oldest announcement.
    private val lastToldAtMs = LinkedHashMap<String, Long>()

    /**
     * True when the ask from [host] may be announced at
     * [nowMs]; recording that it was is part of asking, so a
     * burst of asks behind the first stays quiet. A clock
     * reading earlier than the last one counts as inside the
     * cooldown rather than a fresh chance to nag. Hosts compare
     * case-insensitively, and a missing host shares one bucket:
     * unnamed asks still throttle.
     */
    fun shouldTell(host: String?, nowMs: Long): Boolean {
        val key = host?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val last = lastToldAtMs[key]
        if (last != null && nowMs - last < cooldownMs) return false
        // Re-insert so the cap evicts by announcement order.
        lastToldAtMs.remove(key)
        lastToldAtMs[key] = nowMs
        while (lastToldAtMs.size > maxHosts) {
            lastToldAtMs.remove(lastToldAtMs.keys.first())
        }
        return true
    }

    companion object {
        const val COOLDOWN_MS = 60_000L
        const val MAX_HOSTS = 16
    }
}
