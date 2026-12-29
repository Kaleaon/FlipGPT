package org.webgpt.app

import java.net.URI
import java.util.Locale

/**
 * ChatGPT links tapped in other apps (pure, JVM-tested).
 *
 * FlipGPT declared no VIEW filter for its own site, so a chat or
 * shared-conversation link in a message or email could only open
 * in the phone browser — a touch-first page on a keypad phone,
 * signed in separately from FlipGPT if at all. The manifest now
 * offers FlipGPT for https://chatgpt.com links, and this gate
 * decides what such an intent may load.
 *
 * Only the shapes a person actually sends qualify: the home page
 * (its query kept, so a ?q= prompt link or temporary-chat link
 * still works), a chat, a custom GPT or its chat, and a shared
 * conversation. Everything else — sign-in pages with one-time
 * parameters, settings, foreign or look-alike hosts, plain http,
 * userinfo dressing another host up as this one, a non-standard
 * port, backslashes, whitespace or control characters, an
 * over-long address — loads nothing here; the caller falls back
 * to its ordinary launch. Query and fragment are stripped from
 * chat/share addresses so tracking parameters are never replayed,
 * and the address is rebuilt from the validated parts rather
 * than loaded as handed over.
 */
internal object IncomingLink {

    /** Intent.ACTION_VIEW, copied so this stays pure. */
    const val ACTION_VIEW = "android.intent.action.VIEW"

    private const val MAX_LENGTH = 2048

    // One path segment of a chat/GPT/share id, as the site mints
    // them: letters, digits, dash, underscore, dot, tilde. No
    // percent-escapes — a real id never needs one, and an escaped
    // slash or dot must not smuggle a different path past here.
    private const val SEGMENT = "[A-Za-z0-9._~-]+"

    private val CHAT_PATH = Regex(
        "^/(?:c/$SEGMENT|g/$SEGMENT(?:/c/$SEGMENT)?|share/$SEGMENT)/?$"
    )

    /** The address [action]/[data] may load, or null for none. */
    fun target(action: String?, data: String?): String? {
        if (action != ACTION_VIEW) return null
        return target(data)
    }

    /** [url] rebuilt as a loadable site address, or null. */
    fun target(url: String?): String? {
        if (url.isNullOrEmpty() || url.length > MAX_LENGTH) return null
        if (url.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) {
            return null
        }
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!"https".equals(uri.scheme, ignoreCase = true)) return null
        if (uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        if (uri.host?.lowercase(Locale.ROOT) != SiteConfig.HOME_HOST) {
            return null
        }
        val path = uri.rawPath.orEmpty()
        if (path.isEmpty() || path == "/") {
            val query = uri.rawQuery
            return if (query.isNullOrEmpty()) {
                SiteConfig.HOME_URL
            } else {
                "${SiteConfig.HOME_URL}?$query"
            }
        }
        if (!CHAT_PATH.matches(path)) return null
        return "https://${SiteConfig.HOME_HOST}${path.trimEnd('/')}"
    }
}
