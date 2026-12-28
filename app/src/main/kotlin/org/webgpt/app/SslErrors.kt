package org.webgpt.app

/**
 * What a certificate failure means, and whether it is worth a dialog
 * right now. Plain Kotlin, so the rules can be checked without Android.
 *
 * A certificate error used to fall through to the WebView default,
 * which cancels the load and says nothing: on this phone that is a
 * blank page with no hint that the clock being wrong, a captive
 * portal, or something intercepting the connection is the cause.
 * The load is still always cancelled — there is no "continue anyway"
 * here, ever — but the user is told why, in terms that point at the
 * fix that is actually theirs to make.
 *
 * The callback also fires for subresources, so a page pulling many
 * files from a host with a broken certificate could ask for the
 * dialog again and again. [Gate] shows it once, holds repeats for
 * the same host and kind back for a minute, and forgets the hold
 * when the user chooses Retry, so a retry that fails the same way
 * explains itself again instead of leaving a blank page.
 */
internal object SslErrors {

    /** The failure, grouped by what the user can do about it. */
    enum class Kind {
        /** Certificate not yet valid, expired, or date invalid. */
        DATE,

        /** Certificate issued for a different site. */
        NAME_MISMATCH,

        /** Certificate authority not trusted. */
        UNTRUSTED,

        /** Anything else, including codes this build does not know. */
        INVALID,
    }

    /**
     * Groups an `SslError` primary-error code. The numbers are
     * `android.net.http.SslError`'s constants, spelled out so this
     * stays plain Kotlin for the JVM tests:
     * SSL_NOTYETVALID 0, SSL_EXPIRED 1, SSL_IDMISMATCH 2,
     * SSL_UNTRUSTED 3, SSL_DATE_INVALID 4, SSL_INVALID 5.
     */
    fun kindFor(primaryError: Int): Kind = when (primaryError) {
        0, 1, 4 -> Kind.DATE
        2 -> Kind.NAME_MISMATCH
        3 -> Kind.UNTRUSTED
        else -> Kind.INVALID
    }

    /** One dialog at a time, and no repeat nagging for the same failure. */
    class Gate(private val cooldownMs: Long = COOLDOWN_MS) {

        private var showing = false
        private var lastKey: String? = null
        private var lastShownAtMs = 0L

        /**
         * True when a dialog for [host]/[kind] may go up at [nowMs];
         * recording that it did is part of asking, so a burst of
         * subresource failures behind it stays quiet.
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

        /** The dialog went away without a retry; the cooldown stands. */
        fun dismissed() {
            showing = false
        }

        /**
         * The user chose Retry: forget the cooldown, so the same
         * failure on the retry is explained again rather than
         * swallowed into a blank page.
         */
        fun retryChosen() {
            showing = false
            lastKey = null
        }

        private fun key(host: String?, kind: Kind): String =
            "${host?.lowercase().orEmpty()}|${kind.name}"
    }

    const val COOLDOWN_MS = 60_000L
}
