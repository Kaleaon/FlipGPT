package org.webgpt.app

import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * GET fetches that follow redirects by hand, so private headers
 * (the WebView's cookies, the chat Referer) are only ever re-sent
 * where they belong.
 *
 * HttpURLConnection's built-in redirect following re-sends every
 * request header to the redirect target, whatever host that is:
 * a download link on the site that answers "302 to
 * https://elsewhere.example/" would hand that host the site's
 * session cookies. Here each hop is a fresh connection, and the
 * caller's header block is told whether this hop may carry the
 * private headers — only the first request, and later hops that
 * stay on the same host without an https-to-http downgrade.
 *
 * Redirect targets must stay http(s) with a real host, hops are
 * capped, and callers that started on https for something that
 * must stay encrypted (the self-updater) can refuse a downgrade
 * outright instead of merely dropping the private headers.
 *
 * The decision parts are plain Kotlin/JVM, so they can be checked
 * without Android; only [open] touches the network.
 */
internal object RedirectFetch {

    const val MAX_REDIRECTS = 5

    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    /**
     * Opens [url] and follows redirects, returning the final
     * connection with its response code already read (the caller
     * reads it again, then the body, then disconnects). A redirect
     * that cannot be followed — no Location, a non-http(s) target,
     * too many hops, a refused downgrade — is returned as-is, so
     * the caller's status check reports it instead of saving the
     * redirect page as if it were the file.
     *
     * [configure] runs on every hop before connecting; its second
     * argument says whether private headers may ride this hop.
     */
    fun open(
        url: String,
        httpsOnly: Boolean = false,
        configure: (HttpURLConnection, Boolean) -> Unit,
    ): HttpURLConnection {
        var current = url
        var privateHeaders = true
        var hops = 0
        while (true) {
            val connection = URL(current).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            configure(connection, privateHeaders)
            val code = connection.responseCode
            val next = nextUrl(current, code, connection.getHeaderField("Location"), hops, httpsOnly)
                ?: return connection
            connection.disconnect()
            privateHeaders = privateHeaders && maySendPrivateHeaders(current, next)
            current = next
            hops++
        }
    }

    /**
     * The URL a redirect response points at, or null when this
     * response is not a followable redirect. Relative and
     * protocol-relative Locations resolve against [current].
     */
    fun nextUrl(
        current: String,
        code: Int,
        location: String?,
        hopsDone: Int,
        httpsOnly: Boolean = false,
    ): String? {
        if (code !in REDIRECT_CODES || hopsDone >= MAX_REDIRECTS) return null
        val target = location?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val resolved = try {
            URL(URL(current), target)
        } catch (_: Exception) {
            return null
        }
        val scheme = resolved.protocol.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null
        if (httpsOnly && scheme != "https") return null
        if (resolved.host.isNullOrBlank()) return null
        return resolved.toString()
    }

    /**
     * Whether cookies/Referer set for [from] may be re-sent to
     * [to]: same host (case and one trailing dot aside), no
     * https-to-http downgrade, and the same service — the same
     * effective port, or the plain http-to-https upgrade between
     * the two default ports. A subdomain is a different host here:
     * the cookies were read for one URL, and only that host is
     * known to be entitled to them.
     */
    fun maySendPrivateHeaders(from: String, to: String): Boolean {
        val a = try {
            URL(from)
        } catch (_: Exception) {
            return false
        }
        val b = try {
            URL(to)
        } catch (_: Exception) {
            return false
        }
        val schemeA = a.protocol.lowercase(Locale.ROOT)
        val schemeB = b.protocol.lowercase(Locale.ROOT)
        if (schemeA == "https" && schemeB != "https") return false
        if (normaliseHost(a.host) != normaliseHost(b.host)) return false
        if (normaliseHost(a.host).isEmpty()) return false
        val portA = effectivePort(a)
        val portB = effectivePort(b)
        if (portA == portB) return true
        return schemeA == "http" && schemeB == "https" && portA == 80 && portB == 443
    }

    private fun normaliseHost(host: String?): String =
        host.orEmpty().lowercase(Locale.ROOT).removeSuffix(".")

    private fun effectivePort(url: URL): Int =
        if (url.port >= 0) url.port else url.defaultPort
}
