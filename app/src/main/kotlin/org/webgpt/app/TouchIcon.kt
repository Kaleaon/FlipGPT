package org.webgpt.app

import java.net.URL
import java.util.Locale
import kotlin.math.max

/**
 * Whether the main page's touch icon is worth fetching for
 * Recents. Plain Kotlin, so the rule can be checked without
 * Android; only the download itself lives in [WebClients].
 *
 * onReceivedIcon usually reports a 16-32px favicon, which
 * [TaskIcon] accepts but Recents then shows small beside the
 * chat's name. The same page usually also names a touch icon
 * (apple-touch-icon, typically 180px) through
 * onReceivedTouchIconUrl — but that callback hands over only
 * an address, so FlipGPT has to fetch the image itself. The
 * address is page-supplied, so it is bounded before any
 * network work: https only, a real host, no credentials baked
 * into the address, a sane length, and a byte cap on the
 * answer. No cookies or Referer ride the fetch, and redirects
 * may not downgrade to http (RedirectFetch httpsOnly).
 *
 * A touch icon only replaces what is showing when it is
 * actually larger: a page whose touch icon is the same speck
 * as its favicon changes nothing, and the same address is
 * never fetched twice in a row, so a page re-reporting its
 * icon on every navigation cannot keep the network busy.
 */
internal object TouchIcon {

    /** Longest touch-icon address accepted at all. */
    const val MAX_URL_CHARS = 2_048

    /** Largest touch-icon answer read; icons are small. */
    const val MAX_BYTES = 512 * 1024

    /**
     * Whether [url] may be fetched at all: https, a real
     * host, no embedded credentials, within the length cap.
     */
    fun isFetchableUrl(url: String?): Boolean {
        val candidate = url?.trim().orEmpty()
        if (candidate.isEmpty() || candidate.length > MAX_URL_CHARS) {
            return false
        }
        val parsed = try {
            URL(candidate)
        } catch (_: Exception) {
            return false
        }
        if (parsed.protocol.lowercase(Locale.ROOT) != "https") {
            return false
        }
        if (parsed.host.isNullOrBlank()) return false
        if (!parsed.userInfo.isNullOrEmpty()) return false
        return true
    }

    /**
     * Whether to fetch [url] now: fetchable, not the address
     * last attempted (success or failure — either way the
     * answer is known), and the icon already showing is not
     * already at the size Recents wants.
     */
    fun shouldFetch(
        url: String?,
        lastAttempted: String?,
        currentLongSide: Int,
    ): Boolean {
        if (currentLongSide >= TaskIcon.MAX_TASK_ICON_PX) return false
        if (!isFetchableUrl(url)) return false
        return url?.trim() != lastAttempted
    }

    /**
     * Whether a fetched icon of [width]x[height] is worth
     * showing over the current one: usable by [TaskIcon]'s
     * bounds and strictly larger on its long side.
     */
    fun isImprovement(
        width: Int,
        height: Int,
        currentLongSide: Int,
    ): Boolean =
        TaskIcon.isUsable(width, height) &&
            max(width, height) > currentLongSide

    /**
     * Whether two page hosts are the same site for icon
     * purposes (case and one trailing dot aside), so a fetch
     * that lands after the page moved elsewhere is dropped
     * instead of branding the new site with the old one's
     * icon. Two unnamed hosts share the unnamed bucket,
     * matching [TaskIcon.Tracker].
     */
    fun sameHost(a: String?, b: String?): Boolean =
        normaliseHost(a) == normaliseHost(b)

    private fun normaliseHost(host: String?): String =
        host.orEmpty().trim().lowercase(Locale.ROOT).removeSuffix(".")
}
