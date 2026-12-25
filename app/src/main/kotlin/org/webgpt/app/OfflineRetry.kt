package org.webgpt.app

import java.net.URI
import java.util.Locale

/**
 * Where the offline dialog's Retry goes (pure, JVM-tested).
 *
 * Retry used to load the home page, so a connection drop while a
 * chat was opening threw the user back to the start and the chat
 * had to be found again in the list. Retry now returns to the
 * chat that failed, or to the last chat that was showing.
 *
 * Only an https page on the site's own host qualifies, and never
 * an /auth/ page: a sign-in address can carry one-time parameters
 * that must not be replayed, and a foreign or plain-http address
 * must never be loaded just because it failed once. Anything else
 * falls back to the last chat, then to home (which restarts
 * sign-in cleanly when that is what failed).
 */
internal object OfflineRetry {

    fun target(failingUrl: String?, lastSiteUrl: String?): String =
        usableChatUrl(failingUrl) ?: usableChatUrl(lastSiteUrl) ?: SiteConfig.HOME_URL

    /** [url] itself when Retry may load it, else null. */
    fun usableChatUrl(url: String?): String? {
        if (url.isNullOrBlank() || url.any { it.isWhitespace() || it.isISOControl() }) {
            return null
        }
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!"https".equals(uri.scheme, ignoreCase = true)) return null
        if (uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host != SiteConfig.HOME_HOST && !host.endsWith(".${SiteConfig.HOME_HOST}")) {
            return null
        }
        val path = uri.path.orEmpty()
        if (path == "/auth" || path.startsWith("/auth/")) return null
        return url
    }
}
