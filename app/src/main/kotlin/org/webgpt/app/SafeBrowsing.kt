package org.webgpt.app

/**
 * What a Safe Browsing hit means, and whether it is worth a dialog
 * right now. Plain Kotlin, so the rules can be checked without Android.
 *
 * Safe Browsing is switched on for the main page and for popups, but
 * neither client used to override the hit callback, so a flagged
 * page fell through to the platform default: the load was turned
 * back and nothing was said. On this phone that reads as the link
 * doing nothing, or the sign-in window bouncing for no reason.
 * The page is still always turned back — there is no "continue
 * anyway" here, ever — but the user is told which host was blocked
 * and why (see SafeBrowsingDialogs).
 *
 * Only a main-frame hit is explained: a flagged subresource is
 * dropped quietly instead of interrupting a working page. [Gate]
 * shows one dialog at a time and holds repeats for the same host
 * and kind back for a minute, so a page retrying a flagged address
 * cannot keep the dialog on screen.
 */
internal object SafeBrowsing {

    /** The threat, grouped by what the user needs to hear. */
    enum class Kind {
        /** Flagged as spreading harmful software. */
        MALWARE,

        /** Flagged as a fake sign-in or phishing page. */
        PHISHING,

        /** Flagged for unwanted software. */
        UNWANTED,

        /** Anything else, including codes this build does not know. */
        UNKNOWN,
    }

    /**
     * Groups a Safe Browsing threat-type code. The numbers are
     * `android.webkit.WebView`'s constants, spelled out so this
     * stays plain Kotlin for the JVM tests:
     * SAFE_BROWSING_THREAT_UNKNOWN 0, SAFE_BROWSING_THREAT_MALWARE 1,
     * SAFE_BROWSING_THREAT_UNWANTED_SOFTWARE 2,
     * SAFE_BROWSING_THREAT_PHISHING 3, SAFE_BROWSING_THREAT_BILLING 4.
     * Billing and anything newer land in [Kind.UNKNOWN]: the page is
     * still blocked, the wording just does not guess at the reason.
     */
    fun kindFor(threatType: Int): Kind = when (threatType) {
        1 -> Kind.MALWARE
        2 -> Kind.UNWANTED
        3 -> Kind.PHISHING
        else -> Kind.UNKNOWN
    }

    /** Only the page itself is explained; subresources drop quietly. */
    fun shouldExplain(isForMainFrame: Boolean): Boolean = isForMainFrame

    /** One dialog at a time, and no repeat nagging for the same hit. */
    class Gate(private val cooldownMs: Long = COOLDOWN_MS) {

        private var showing = false
        private var lastKey: String? = null
        private var lastShownAtMs = 0L

        /**
         * True when a dialog for [host]/[kind] may go up at [nowMs];
         * recording that it did is part of asking, so a burst of
         * repeat hits behind it stays quiet.
         */
        fun tryShow(host: String?, kind: Kind, nowMs: Long): Boolean {
            if (showing) return false
            val key = key(host, kind)
            if (key == lastKey && nowMs - lastShownAtMs < cooldownMs) return false
            showing = true
            lastKey = key
            lastShownAtMs = nowMs
            return true
        }

        /** The dialog went away; the cooldown stands. */
        fun dismissed() {
            showing = false
        }

        private fun key(host: String?, kind: Kind): String =
            "${host?.lowercase().orEmpty()}|${kind.name}"
    }

    const val COOLDOWN_MS = 60_000L
}
