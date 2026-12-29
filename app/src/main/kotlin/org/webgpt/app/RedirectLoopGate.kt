package org.webgpt.app

import java.util.Locale

/**
 * Whether to tell the user a page just bounced itself in a
 * redirect loop, and how to name the site that did it. Plain
 * Kotlin, so the rule can be checked without Android.
 *
 * FlipGPT always stops the load (see RedirectLoopNotice), but a
 * broken site can loop again on every retry or reload. The first
 * loop from a host is worth a toast — otherwise the page just
 * looks dead when the link does nothing — repeats from the same
 * host inside a minute are not. A different host is a different
 * fact, so it gets its own announcement; the remembered hosts are
 * capped so a page cycling hostnames cannot grow the map without
 * bound (the oldest announcement is forgotten first, which only
 * risks one extra toast).
 */
internal class RedirectLoopGate(
    private val cooldownMs: Long = COOLDOWN_MS,
    private val maxHosts: Int = MAX_HOSTS,
) {

    // Insertion-ordered: the first entry is the oldest announcement.
    private val lastToldAtMs = LinkedHashMap<String, Long>()

    /**
     * True when the loop on [host] may be announced at [nowMs];
     * recording that it was is part of asking, so a burst of loops
     * behind the first stays quiet. A clock reading earlier than
     * the last one counts as inside the cooldown rather than a
     * fresh chance to nag. Hosts compare case-insensitively, and a
     * missing host shares one bucket: unnamed loops still throttle.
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
         * The host of [url] as it may be shown in the toast, or
         * null when there is nothing safe to show. The address
         * comes from the page, so only the authority's host part
         * survives — no userinfo, port, path or query — and
         * control and direction-spoofing characters are stripped
         * and the length bounded before it reaches the screen.
         * A malformed address names no host rather than guessing.
         */
        fun hostFromUrl(url: String?): String? {
            val trimmed = url?.trim().orEmpty()
            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd <= 0) return null
            val authority = trimmed.substring(schemeEnd + 3)
                .takeWhile { it != '/' && it != '?' && it != '#' }
            // Userinfo, when present, ends at the last '@'; what
            // follows is the host (and maybe a port).
            val hostAndPort = authority.substringAfterLast('@')
            val host = if (hostAndPort.startsWith("[")) {
                // Bracketed IPv6 literal: the host is inside, the
                // port (if any) after the closing bracket.
                val close = hostAndPort.indexOf(']')
                if (close <= 1) return null
                hostAndPort.substring(1, close)
            } else {
                hostAndPort.substringBefore(':')
            }
            val cleaned = host
                .filter { ch ->
                    !ch.isISOControl() && !ch.isWhitespace() &&
                        ch !in '\u202A'..'\u202E' &&
                        ch !in '\u2066'..'\u2069' && ch != '\u200E' && ch != '\u200F'
                }
                .lowercase(Locale.ROOT)
                .take(MAX_HOST_CHARS)
            return cleaned.ifEmpty { null }
        }
    }
}
