package org.webgpt.app

import java.util.Locale

/**
 * Whether to tell the user the site itself answered a page load
 * with an HTTP error, and which plain-words kind it was. Plain
 * Kotlin, so the rule can be checked without Android.
 *
 * Neither WebView client used to override onReceivedHttpError, so
 * a 404, a 403 refusal or a 500 from the server just rendered
 * whatever bare page the server sent (or nothing at all) — on a
 * keypad that reads as the link doing nothing, and a sign-in
 * window failing this way bounces with no reason given. Only the
 * main frame is announced: subresource and API failures are the
 * page's business, and announcing them would toast over a working
 * chat. 401 and 407 stay silent here because the HTTP sign-in
 * dialog already answers those; a second message for one failure
 * would stack. The page the server sent is left exactly as it is —
 * this only adds the explanation.
 *
 * A broken site can answer the same error on every retry, so
 * repeats for the same host and status inside a minute stay
 * quiet; a different host or status is a different fact. The
 * remembered pairs are capped so a page cycling hostnames cannot
 * grow the map without bound (the oldest announcement is
 * forgotten first, which only risks one extra toast).
 */
internal class HttpErrorGate(
    private val cooldownMs: Long = COOLDOWN_MS,
    private val maxPairs: Int = MAX_PAIRS,
) {

    /** What the error means in plain words, for the toast. */
    enum class Kind { NOT_FOUND, REFUSED, GONE, TOO_MANY, SERVER, OTHER }

    // Insertion-ordered: the first entry is the oldest announcement.
    private val lastToldAtMs = LinkedHashMap<String, Long>()

    /**
     * The kind to announce for a load answered [statusCode] in the
     * main frame ([isForMainFrame]) on [host] at [nowMs], or null
     * to stay quiet. Recording the announcement is part of asking,
     * so a burst behind the first stays quiet. A clock reading
     * earlier than the last one counts as inside the cooldown
     * rather than a fresh chance to nag. Hosts compare
     * case-insensitively, and a missing host shares one bucket per
     * status: unnamed errors still throttle.
     */
    fun shouldTell(
        statusCode: Int,
        isForMainFrame: Boolean,
        host: String?,
        nowMs: Long,
    ): Kind? {
        if (!isForMainFrame) return null
        if (statusCode < 400 || statusCode == 401 || statusCode == 407) return null
        val key = host?.trim()?.lowercase(Locale.ROOT).orEmpty() + "|" + statusCode
        val last = lastToldAtMs[key]
        if (last != null && nowMs - last < cooldownMs) return null
        // Re-insert so the cap evicts by announcement order.
        lastToldAtMs.remove(key)
        lastToldAtMs[key] = nowMs
        while (lastToldAtMs.size > maxPairs) {
            lastToldAtMs.remove(lastToldAtMs.keys.first())
        }
        return kindOf(statusCode)
    }

    companion object {
        const val COOLDOWN_MS = 60_000L
        const val MAX_PAIRS = 16

        /** The plain-words kind of an HTTP error status. */
        fun kindOf(statusCode: Int): Kind = when {
            statusCode == 404 -> Kind.NOT_FOUND
            statusCode == 403 -> Kind.REFUSED
            statusCode == 410 -> Kind.GONE
            statusCode == 429 -> Kind.TOO_MANY
            statusCode >= 500 -> Kind.SERVER
            else -> Kind.OTHER
        }
    }
}
