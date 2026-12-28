package org.webgpt.app

import android.content.Context
import android.net.Uri
import java.util.Locale

/**
 * Decides where a navigation goes: inside the app, to the system browser, or nowhere.
 *
 * The allowlist itself lives in [SiteConfig.ALLOWED_HOSTS]. This file holds the
 * rules for the sign-in chain, which are the same for any site that logs in through Google.
 */
object NavigationPolicy {

    enum class Decision {
        /** Let the WebView load the URL itself. */
        LOAD,

        /** Hand the URL to the system browser or another app. */
        OPEN_EXTERNALLY,

        /** Drop the navigation. */
        BLOCK,
    }

    /**
     * Second sign-in hop, confirmed on a device: after accounts.youtube.com,
     * Google sets the session cookie on its country domain, accounts.google.<suffix>.
     * The suffix depends on the account's country, so the hop is checked against
     * Google's own list (https://www.google.com/supported_domains, fetched
     * 2026-10-18, without ".com", which [isAllowedHost] already covers). It is an
     * exact "accounts.google." + suffix match, never a pattern.
     */
    private val GOOGLE_COUNTRY_SUFFIXES: Set<String> = (
        "ad ae al am as at az ba be bf bg bi bj bs bt by ca cat cd cf cg ch " +
            "ci cl cm cn co.ao co.bw co.ck co.cr co.id co.il co.in co.jp co.ke " +
            "co.kr co.ls co.ma co.mz co.nz co.th co.tz co.ug co.uk co.uz co.ve " +
            "co.vi co.za co.zm co.zw com.af com.ag com.ar com.au com.bd com.bh " +
            "com.bn com.bo com.br com.bz com.co com.cu com.cy com.do com.ec " +
            "com.eg com.et com.fj com.gh com.gi com.gt com.hk com.jm com.kh " +
            "com.kw com.lb com.ly com.mm com.mt com.mx com.my com.na com.ng " +
            "com.ni com.np com.om com.pa com.pe com.pg com.ph com.pk com.pr " +
            "com.py com.qa com.sa com.sb com.sg com.sl com.sv com.tj com.tr " +
            "com.tw com.ua com.uy com.vc com.vn cv cz de dj dk dm dz ee es fi " +
            "fm fr ga ge gg gl gm gr gy hn hr ht hu ie im iq is it je jo kg ki " +
            "kz la li lk lt lu lv md me mg mk ml mn mu mv mw ne nl no nr nu pl " +
            "pn ps pt ro rs ru rw sc se sh si sk sm sn so sr st td tg tl tm tn " +
            "to tt vu ws"
        ).split(" ").toSet()

    private const val GOOGLE_ACCOUNTS_PREFIX = "accounts.google."

    /**
     * True for exactly the listed domain or any subdomain of it ("chatgpt.com",
     * "auth.openai.com"), never for look-alikes such as "evilchatgpt.com".
     */
    fun isAllowedHost(host: String?): Boolean =
        host != null && SiteConfig.ALLOWED_HOSTS.any { hostIs(host, it) }

    /** True for the site's own hosts only (not the sign-in hosts of [SiteConfig.ALLOWED_HOSTS]). */
    fun isSiteHost(host: String?): Boolean =
        host != null && SiteConfig.SITE_HOSTS.any { hostIs(host, it) }

    /**
     * True when a popup page has landed back on the site after signing in: an
     * https page on the site's own host (or a subdomain) and not one of its
     * auth pages. Only the path decides that, so a chat whose query or
     * fragment merely mentions /auth/ still counts as finished, and a plain
     * http landing never does: the popup handler loads this URL in the main
     * WebView, so accepting http would downgrade the signed-in session.
     */
    fun isLoginFinishedUrl(url: String): Boolean {
        val uri = parse(url) ?: return false
        return isLoginFinishedParts(uri.scheme, uri.host, uri.path)
    }

    /** Pure core of [isLoginFinishedUrl], split out so JVM tests can pin it. */
    internal fun isLoginFinishedParts(scheme: String?, host: String?, path: String?): Boolean {
        if (!"https".equals(scheme, ignoreCase = true)) return false
        if (host == null || !hostIs(host, SiteConfig.HOME_HOST)) return false
        val p = path.orEmpty()
        return p != "/auth" && !p.startsWith("/auth/")
    }

    /**
     * The host in the one form comparisons use, or null when it cannot be a
     * real DNS name. A single trailing dot is the same host ("chatgpt.com."
     * is chatgpt.com), so it is stripped instead of sending a site link to
     * the browser; empty labels (".chatgpt.com", "a..chatgpt.com") are not
     * names a browser would resolve to the site, so they never match.
     */
    private fun normalizeHost(host: String): String? {
        val h = host.lowercase(Locale.ROOT).removeSuffix(".")
        if (h.isEmpty() || h.startsWith(".") || h.contains("..")) return null
        return h
    }

    private fun hostIs(host: String, domain: String): Boolean {
        val h = normalizeHost(host) ?: return false
        return h == domain || h.endsWith(".$domain")
    }

    private fun parse(url: String?): Uri? =
        if (url == null) null else runCatching { Uri.parse(url) }.getOrNull()

    private fun Uri.isHttps(): Boolean = "https".equals(scheme, ignoreCase = true)

    /** True for the pages that mark a popup as a sign-in popup. */
    fun isLoginChainUrl(url: String?): Boolean {
        val uri = parse(url) ?: return false
        return isLoginChainParts(uri.scheme, uri.host)
    }

    /** Pure core of [isLoginChainUrl], split out so JVM tests can pin it. */
    internal fun isLoginChainParts(scheme: String?, host: String?): Boolean =
        "https".equals(scheme, ignoreCase = true) && host != null &&
            SiteConfig.SIGN_IN_CHAIN_HOSTS.any { hostIs(host, it) }

    /**
     * True for a login hop host: a [SiteConfig.LOGIN_HOP_HOSTS] host or
     * accounts.google.<country>. The caller checks https; a hop is only ever
     * trusted over https (see [isLoginHopUrl]).
     */
    internal fun isLoginHopHost(host: String?): Boolean {
        if (host == null) return false
        if (SiteConfig.LOGIN_HOP_HOSTS.any { hostIs(host, it) }) return true
        val h = normalizeHost(host) ?: return false
        return h.startsWith(GOOGLE_ACCOUNTS_PREFIX) &&
            h.removePrefix(GOOGLE_ACCOUNTS_PREFIX) in GOOGLE_COUNTRY_SUFFIXES
    }

    /** True for an https URL on a login hop host. */
    private fun isLoginHopUrl(uri: Uri): Boolean =
        uri.isHttps() && isLoginHopHost(uri.host)

    /**
     * True if the page a WebView is on right now belongs to the sign-in chain
     * (accounts.google.com, auth.openai.com or a login hop host). A navigation
     * started from such a page is part of the login. One started from a chat page
     * is a link the user tapped.
     */
    fun isSignInContextUrl(url: String?): Boolean {
        val uri = parse(url) ?: return false
        return isLoginChainUrl(url) || isLoginHopUrl(uri)
    }

    /**
     * Main-frame host policy. Only ChatGPT, OpenAI and Google's sign-in entry
     * point load from anywhere. The rest of the allowlist (google.com, gemini,
     * googleusercontent.com, gstatic.com) loads in the app only while a sign-in
     * is in progress: the login chain hops through those hosts, but a link the
     * user taps in a chat goes to the browser. Iframes keep the full allowlist
     * (see [decideFrame]) so embedded Google widgets work.
     */
    private fun isMainFrameHostAllowed(host: String, signInContext: Boolean, loginHop: Boolean): Boolean {
        if (SiteConfig.MAIN_FRAME_HOSTS.any { hostIs(host, it) } || loginHop) return true
        return signInContext && isAllowedHost(host)
    }

    /**
     * Policy for the main frame and for popups.
     *
     * blob:, data:, about: and javascript: load in place, as in the original
     * release. Blocking them would break any site feature that navigates to
     * generated content. The schemes a user can meaningfully hand to another
     * app (mailto:, tel:, market:, ...) open externally. An intent: URL is
     * blocked, not handed over: it names an arbitrary app component for
     * Android to launch, which a page link must never get to choose.
     * Everything else is
     * blocked rather than loaded: file:/content: would put local files in
     * reach of the page, and an unrecognised scheme (chrome:, view-source:,
     * a random app scheme) loaded in the WebView only ever produced an error
     * page in place of the chat. A scheme-less URL still loads, as before:
     * shouldOverrideUrlLoading normally receives absolute URLs, and dropping
     * a relative one the WebView could have resolved helps nobody.
     */
    fun decideMainFrame(url: String?, signInContext: Boolean): Decision {
        val uri = parse(url) ?: return Decision.LOAD
        return decideMainFrameParts(uri.scheme, uri.host, signInContext, isLoginHopUrl(uri))
    }

    /** Pure core of [decideMainFrame]; [loginHop] is the https-checked hop test. */
    internal fun decideMainFrameParts(
        scheme: String?,
        host: String?,
        signInContext: Boolean,
        loginHop: Boolean,
    ): Decision = when (scheme?.lowercase(Locale.ROOT)) {
        "http", "https" -> when {
            host == null -> Decision.BLOCK
            isMainFrameHostAllowed(host, signInContext, loginHop) -> Decision.LOAD
            else -> Decision.OPEN_EXTERNALLY
        }
        "mailto", "tel", "sms", "geo", "market" -> Decision.OPEN_EXTERNALLY
        "blob", "data", "about", "javascript", null -> Decision.LOAD
        else -> Decision.BLOCK
    }

    /**
     * Policy for iframes: the full allowlist plus the login hops. URLs without a
     * host (blob:, data:) must load. Blocking them broke ChatGPT's embedded
     * investigation panel with "Error loading application: Runtime error", since
     * that panel is an iframe app whose URL has no host.
     *
     * The scheme is checked, not just the host: this used to look at the host
     * alone, so an iframe navigating to file://chatgpt.com/... or
     * content://chatgpt.com/... loaded on the strength of an allowed-looking
     * host, and intent:/tel:/market: frames were handed to another app with
     * no user gesture at all. Only http(s) frames get the host policy; the
     * generated-content schemes load; everything else is dropped. (The
     * legacy pre-API-24 callback cannot tell frames from the main frame and
     * also lands here, so on those versions a main-frame mailto:/tel: is
     * dropped instead of loaded into an error page; the Schok is API 27 and
     * takes the request-based callback.)
     */
    fun decideFrame(url: String?): Decision {
        val uri = parse(url) ?: return Decision.LOAD
        return decideFrameParts(uri.scheme, uri.host, isLoginHopUrl(uri))
    }

    /** Pure core of [decideFrame]; [loginHop] is the https-checked hop test. */
    internal fun decideFrameParts(scheme: String?, host: String?, loginHop: Boolean): Decision =
        when (scheme?.lowercase(Locale.ROOT)) {
            "http", "https" -> when {
                host == null -> Decision.BLOCK
                isAllowedHost(host) || loginHop -> Decision.LOAD
                else -> Decision.OPEN_EXTERNALLY
            }
            "blob", "data", "about", "javascript", null -> Decision.LOAD
            else -> Decision.BLOCK
        }
}

/**
 * Carries out [this] decision for [url].
 *
 * @return the value for shouldOverrideUrlLoading: true if the WebView must not load the URL.
 */
internal fun NavigationPolicy.Decision.apply(context: Context, url: String): Boolean = when (this) {
    NavigationPolicy.Decision.LOAD -> false
    NavigationPolicy.Decision.OPEN_EXTERNALLY -> {
        context.openInBrowser(url)
        true
    }
    NavigationPolicy.Decision.BLOCK -> true
}
