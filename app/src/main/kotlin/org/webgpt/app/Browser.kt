package org.webgpt.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import java.util.Locale

/**
 * Which addresses may leave FlipGPT for another app. Plain Kotlin, so the
 * rule can be checked without Android.
 *
 * [openInBrowser] is fed from places the app does not fully control: a
 * link highlighted in the page, the release address in a GitHub response,
 * a main-frame navigation the policy sends outside. Handing any of those
 * to ACTION_VIEW unchecked lets the address choose what runs — an
 * intent: URL names an arbitrary app component, file:/content: point at
 * local data, javascript:/data: are page content, not destinations. Only
 * the schemes a person can meaningfully open elsewhere are allowed, and
 * only in their ordinary shape: no leading/trailing whitespace or control
 * characters to smuggle a scheme past one parser and into another, no
 * userinfo dressing a foreign host up as a familiar one
 * (https://chatgpt.com@evil.example), no backslashes in a hierarchical
 * address (browsers read them as slashes, other parsers do not).
 */
internal object ExternalOpen {

    private val ALLOWED_SCHEMES = setOf("http", "https", "mailto", "tel", "sms", "geo", "market")

    /** Schemes whose address is `//authority/...` rather than an opaque part. */
    private val HIERARCHICAL_SCHEMES = setOf("http", "https", "market")

    fun isAllowed(url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        if (url.first().isWhitespace() || url.last().isWhitespace()) return false
        if (url.any { it.code < 0x20 || it.code == 0x7f }) return false
        val colon = url.indexOf(':')
        if (colon <= 0) return false
        val scheme = url.substring(0, colon)
        if (!scheme.first().isLetter() ||
            !scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }
        ) {
            return false
        }
        val lowerScheme = scheme.lowercase(Locale.ROOT)
        if (lowerScheme !in ALLOWED_SCHEMES) return false
        val rest = url.substring(colon + 1)
        if (rest.isEmpty()) return false
        if (lowerScheme in HIERARCHICAL_SCHEMES) {
            if (!rest.startsWith("//") || '\\' in rest) return false
            val authority = rest.substring(2).takeWhile { it != '/' && it != '?' && it != '#' }
            if (authority.isEmpty() || '@' in authority) return false
        } else if (rest.startsWith("/")) {
            // mailto:/tel:/sms:/geo: carry an opaque address, never a path.
            return false
        }
        return true
    }
}

/** Opens [url] in the user's default browser, or shows a toast if nothing can handle it. */
internal fun Context.openInBrowser(url: String) {
    if (!ExternalOpen.isAllowed(url)) {
        Toast.makeText(this, R.string.external_open_refused, Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        // FlipGPT itself now answers for chatgpt.com links, so a
        // plain VIEW of one could land straight back here when
        // the user asked for the browser (and made FlipGPT their
        // default for those links). For a site address, offer
        // the chooser with FlipGPT left out of it; every other
        // address keeps the ordinary default-app route.
        val intent = if (
            IncomingLink.target(url) != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
        ) {
            Intent.createChooser(view, null).putExtra(
                Intent.EXTRA_EXCLUDE_COMPONENTS,
                arrayOf(ComponentName(this, MainActivity::class.java)),
            )
        } else {
            view
        }
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(this, R.string.external_open_no_app, Toast.LENGTH_SHORT).show()
    }
}
