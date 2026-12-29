package org.webgpt.app

import java.util.Locale

/**
 * Whether to tell the user a server just asked for a client
 * certificate, and how to name that server. Plain Kotlin, so the
 * rule can be checked without Android.
 *
 * FlipGPT never answers with a certificate (see ClientCertDenial),
 * but a server can ask again on every retry or reload. The first
 * ask from a host is worth a toast — otherwise the page just looks
 * broken when its sign-in does nothing — repeats from the same
 * host inside a minute are not. A different host is a different
 * fact, so it gets its own announcement; the remembered hosts are
 * capped so a page cycling hostnames cannot grow the map without
 * bound (the oldest announcement is forgotten first, which only
 * risks one extra toast).
 */
internal class ClientCertGate(
    private val cooldownMs: Long = COOLDOWN_MS,
    private val maxHosts: Int = MAX_HOSTS,
) {

    // Insertion-ordered: the first entry is the oldest announcement.
    private val lastToldAtMs = LinkedHashMap<String, Long>()

    /**
     * True when the denial for [host] may be announced at [nowMs];
     * recording that it was is part of asking, so a burst of asks
     * behind the first stays quiet. A clock reading earlier than
     * the last one counts as inside the cooldown rather than a
     * fresh chance to nag. Hosts compare case-insensitively, and a
     * missing host shares one bucket: unnamed asks still throttle.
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
        const val MAX_HOST_CHARS = 80

        /**
         * The host as it may be shown in the toast, or null when
         * there is nothing safe to show. The name comes from the
         * server, so control and direction-spoofing characters are
         * stripped and the length is bounded before it reaches the
         * screen.
         */
        fun displayHost(host: String?): String? {
            val cleaned = host.orEmpty()
                .filter { ch ->
                    !ch.isISOControl() && ch !in '\u202A'..'\u202E' &&
                        ch !in '\u2066'..'\u2069' && ch != '\u200E' && ch != '\u200F'
                }
                .trim()
                .take(MAX_HOST_CHARS)
                .trim()
            return cleaned.ifEmpty { null }
        }
    }
}
