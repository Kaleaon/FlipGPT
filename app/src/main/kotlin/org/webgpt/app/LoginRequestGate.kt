package org.webgpt.app

import java.util.Locale

/**
 * Whether to tell the user a page just asked FlipGPT to sign
 * them in automatically. Plain Kotlin, so the rule can be
 * checked without Android.
 *
 * FlipGPT never answers that ask with an account (see
 * LoginRequestNotice), but a page can ask again on every retry
 * or reload. The first ask from a host for a given realm is
 * worth a toast — otherwise sign-in just looks stuck when
 * nothing happens — repeats inside a minute are not. A
 * different host or realm is a different fact, so it gets its
 * own announcement; the remembered pairs are capped so a page
 * cycling hostnames or realms cannot grow the map without
 * bound (the oldest announcement is forgotten first, which
 * only risks one extra toast). The realm is only a throttle
 * key, bounded before it is stored: it comes from the page, so
 * it is never shown, and neither is the account the page named.
 */
internal class LoginRequestGate(
    private val cooldownMs: Long = COOLDOWN_MS,
    private val maxPairs: Int = MAX_PAIRS,
) {

    // Insertion-ordered: the first entry is the oldest announcement.
    private val lastToldAtMs = LinkedHashMap<String, Long>()

    /**
     * True when the ask from [host] for [realm] may be announced
     * at [nowMs]; recording that it was is part of asking, so a
     * burst of asks behind the first stays quiet. A clock reading
     * earlier than the last one counts as inside the cooldown
     * rather than a fresh chance to nag. Hosts and realms compare
     * case-insensitively, and a missing host or realm shares one
     * bucket: unnamed asks still throttle.
     */
    fun shouldTell(host: String?, realm: String?, nowMs: Long): Boolean {
        val key = host?.trim()?.lowercase(Locale.ROOT).orEmpty() + "|" +
            realm?.trim()?.lowercase(Locale.ROOT).orEmpty()
                .take(MAX_REALM_CHARS)
        val last = lastToldAtMs[key]
        if (last != null && nowMs - last < cooldownMs) return false
        // Re-insert so the cap evicts by announcement order.
        lastToldAtMs.remove(key)
        lastToldAtMs[key] = nowMs
        while (lastToldAtMs.size > maxPairs) {
            lastToldAtMs.remove(lastToldAtMs.keys.first())
        }
        return true
    }

    companion object {
        const val COOLDOWN_MS = 60_000L
        const val MAX_PAIRS = 16
        const val MAX_REALM_CHARS = 120
    }
}
