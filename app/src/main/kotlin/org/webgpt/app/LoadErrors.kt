package org.webgpt.app

/**
 * Which page-load failures are worth the connection-problem dialog.
 * Plain Kotlin, so the rules can be checked without Android.
 *
 * The main page explained every main-frame failure as a connection
 * problem, including ones that are nothing of the sort: a redirect
 * hop to an address the WebView cannot open (intent:, mailto: —
 * redirect hops skip shouldOverrideUrlLoading, so the policy never
 * sees them), a bad address, a missing file, a Safe Browsing block,
 * or a certificate handshake failure the certificate dialog already
 * explains. Each raised "check your internet connection" over a
 * working connection, and Retry then reloaded the chat out from
 * under whatever the page was doing.
 *
 * A popup had the opposite problem: no error handling at all, so a
 * sign-in window that lost the connection sat blank with no hint
 * and no Retry — Back closed it and sign-in started over.
 *
 * Only main-frame failures that a retry could plausibly fix are
 * explained, in both places. Everything else keeps the WebView's
 * own handling (or silence), exactly as a subresource failure does.
 */
internal object LoadErrors {

    /**
     * True when a load failure with [errorCode] in the main frame
     * ([isForMainFrame]) should raise the connection-problem dialog.
     *
     * The numbers are `WebViewClient`'s ERROR_* constants, spelled
     * out so this stays plain Kotlin for the JVM tests:
     * ERROR_UNKNOWN -1, ERROR_HOST_LOOKUP -2,
     * ERROR_UNSUPPORTED_AUTH_SCHEME -3, ERROR_AUTHENTICATION -4,
     * ERROR_PROXY_AUTHENTICATION -5, ERROR_CONNECT -6, ERROR_IO -7,
     * ERROR_TIMEOUT -8, ERROR_REDIRECT_LOOP -9,
     * ERROR_UNSUPPORTED_SCHEME -10, ERROR_FAILED_SSL_HANDSHAKE -11,
     * ERROR_BAD_URL -12, ERROR_FILE -13, ERROR_FILE_NOT_FOUND -14,
     * ERROR_TOO_MANY_REQUESTS -15, ERROR_UNSAFE_RESOURCE -16.
     *
     * Explained: the connection itself (host lookup, connect, I/O,
     * timeout), a redirect loop or a too-many-requests refusal a
     * later retry can get past, and the unknown catch-all, which
     * is how some WebView builds report a plain network drop.
     * Not explained: authentication (not a connection problem, and
     * Retry cannot answer it), an address or scheme the WebView
     * cannot open, a file problem, an unsafe resource Safe
     * Browsing already handled, and a certificate handshake
     * failure, which the certificate dialog explains on its own —
     * two dialogs for one failure would stack.
     */
    fun shouldExplain(errorCode: Int, isForMainFrame: Boolean): Boolean {
        if (!isForMainFrame) return false
        return when (errorCode) {
            -1, -2, -6, -7, -8, -9, -15 -> true
            else -> false
        }
    }
}
