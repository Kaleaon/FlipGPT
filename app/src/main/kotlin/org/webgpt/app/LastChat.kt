package org.webgpt.app

import java.net.URI
import java.util.Locale

/**
 * Reopening the chat that was left (pure, JVM-tested).
 *
 * A fresh launch used to open the home page, so closing FlipGPT
 * (or the phone killing it) meant finding the conversation again
 * in the history drawer — several D-pad steps before typing could
 * continue. The address of the chat on screen is now remembered
 * in FlipGPT's own preferences and reopened on the next launch.
 *
 * Only a real chat address is ever remembered: https on the site
 * host itself, a /c/<id> path (or a custom GPT's /g/<slug>/c/<id>),
 * with any query or fragment stripped, so one-time parameters are
 * never stored or replayed. Going home — a new chat, or a
 * temporary one — forgets it, so the next launch opens fresh
 * exactly when the user left it fresh. Other pages (settings,
 * sign-in) leave the remembered chat alone. A share into FlipGPT
 * always starts fresh, so shared text or a file can never land
 * in an old conversation by accident. The Settings switch turns
 * the whole thing off and forgets the stored address.
 */
internal object LastChat {

    private val CHAT_PATH = Regex(
        "^/(?:g/[A-Za-z0-9_-]+/)?c/[A-Za-z0-9_-]+$"
    )

    /** [url] stripped to a rememberable chat address, or null. */
    fun remembered(url: String?): String? {
        val usable = OfflineRetry.usableChatUrl(url) ?: return null
        val uri = runCatching { URI(usable) }.getOrNull() ?: return null
        if (uri.host?.lowercase(Locale.ROOT) != SiteConfig.HOME_HOST) {
            return null
        }
        val path = uri.path.orEmpty()
        if (!CHAT_PATH.matches(path)) return null
        return "https://${SiteConfig.HOME_HOST}$path"
    }

    /**
     * The stored value after the main page showed [url]: a chat
     * replaces it, home clears it, anything else keeps it (a
     * stored value that no longer qualifies is dropped).
     */
    fun update(current: String?, url: String?): String? {
        remembered(url)?.let { return it }
        if (isHome(url)) return null
        return remembered(current)
    }

    /** Where a fresh launch goes. */
    fun launchTarget(
        stored: String?,
        reopenEnabled: Boolean,
        shareIntent: Boolean,
    ): String =
        if (reopenEnabled && !shareIntent) {
            remembered(stored) ?: SiteConfig.HOME_URL
        } else {
            SiteConfig.HOME_URL
        }

    fun isHome(url: String?): Boolean {
        val usable = OfflineRetry.usableChatUrl(url) ?: return false
        val uri = runCatching { URI(usable) }.getOrNull() ?: return false
        if (uri.host?.lowercase(Locale.ROOT) != SiteConfig.HOME_HOST) {
            return false
        }
        val path = uri.path.orEmpty()
        return path.isEmpty() || path == "/"
    }
}
