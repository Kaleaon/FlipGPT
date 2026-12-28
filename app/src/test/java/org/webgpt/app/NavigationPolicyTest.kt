package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the navigation allowlist: which hosts load in the app, which go to
 * the browser, and which schemes never load at all. This policy decides
 * where a signed-in session can be navigated, so it is tested directly
 * rather than only through the WebView callbacks that call it.
 */
class NavigationPolicyTest {

    private val load = NavigationPolicy.Decision.LOAD
    private val external = NavigationPolicy.Decision.OPEN_EXTERNALLY
    private val block = NavigationPolicy.Decision.BLOCK

    @Test
    fun allowedHostsMatchExactlyOrBySubdomain() {
        assertTrue(NavigationPolicy.isAllowedHost("chatgpt.com"))
        assertTrue(NavigationPolicy.isAllowedHost("auth.openai.com"))
        assertTrue(NavigationPolicy.isAllowedHost("CHATGPT.COM"))
        // A trailing dot is the same DNS host, not a different site.
        assertTrue(NavigationPolicy.isAllowedHost("chatgpt.com."))
        assertFalse(NavigationPolicy.isAllowedHost("evilchatgpt.com"))
        assertFalse(NavigationPolicy.isAllowedHost("chatgpt.com.evil.example"))
        assertFalse(NavigationPolicy.isAllowedHost(".chatgpt.com"))
        assertFalse(NavigationPolicy.isAllowedHost("a..chatgpt.com"))
        assertFalse(NavigationPolicy.isAllowedHost(""))
        assertFalse(NavigationPolicy.isAllowedHost(null))
    }

    @Test
    fun siteHostsExcludeSignInHosts() {
        // Camera/microphone origins: the site itself, never Google sign-in.
        assertTrue(NavigationPolicy.isSiteHost("chatgpt.com"))
        assertTrue(NavigationPolicy.isSiteHost("openai.com"))
        assertFalse(NavigationPolicy.isSiteHost("accounts.google.com"))
        assertFalse(NavigationPolicy.isSiteHost("google.com"))
    }

    @Test
    fun loginFinishedNeedsHttpsSitePathOutsideAuth() {
        assertTrue(NavigationPolicy.isLoginFinishedParts("https", "chatgpt.com", "/"))
        assertTrue(NavigationPolicy.isLoginFinishedParts("https", "chatgpt.com", "/c/abc"))
        assertTrue(NavigationPolicy.isLoginFinishedParts("https", "chatgpt.com", null))
        // The query/fragment mentioning /auth/ is not the path; the old
        // whole-URL contains() check kept such a popup open forever.
        assertTrue(NavigationPolicy.isLoginFinishedParts("https", "chatgpt.com", "/c/abc"))
        assertFalse(NavigationPolicy.isLoginFinishedParts("https", "chatgpt.com", "/auth"))
        assertFalse(NavigationPolicy.isLoginFinishedParts("https", "chatgpt.com", "/auth/login"))
        // Plain http must not count: the popup handler loads this URL in
        // the main WebView, so accepting it would downgrade the session.
        assertFalse(NavigationPolicy.isLoginFinishedParts("http", "chatgpt.com", "/c/abc"))
        assertFalse(NavigationPolicy.isLoginFinishedParts("https", "evil.example", "/c/abc"))
        assertFalse(NavigationPolicy.isLoginFinishedParts("https", null, "/c/abc"))
    }

    @Test
    fun loginChainAndHopHosts() {
        assertTrue(NavigationPolicy.isLoginChainParts("https", "accounts.google.com"))
        assertTrue(NavigationPolicy.isLoginChainParts("https", "auth.openai.com"))
        assertFalse(NavigationPolicy.isLoginChainParts("http", "accounts.google.com"))
        assertFalse(NavigationPolicy.isLoginChainParts("https", "chatgpt.com"))

        assertTrue(NavigationPolicy.isLoginHopHost("accounts.youtube.com"))
        assertTrue(NavigationPolicy.isLoginHopHost("accounts.google.co.uk"))
        assertTrue(NavigationPolicy.isLoginHopHost("accounts.google.de"))
        assertFalse(NavigationPolicy.isLoginHopHost("accounts.google.evil.example"))
        assertFalse(NavigationPolicy.isLoginHopHost("accounts.google.com.evil.example"))
        assertFalse(NavigationPolicy.isLoginHopHost("youtube.com"))
        assertFalse(NavigationPolicy.isLoginHopHost(null))
    }

    @Test
    fun mainFrameLoadsSiteAndSignInEntryOnly() {
        fun main(scheme: String?, host: String?, signIn: Boolean = false, hop: Boolean = false) =
            NavigationPolicy.decideMainFrameParts(scheme, host, signIn, hop)

        assertEquals(load, main("https", "chatgpt.com"))
        assertEquals(load, main("https", "auth.openai.com"))
        assertEquals(load, main("https", "accounts.google.com"))
        // The wider allowlist loads only mid-sign-in; a tapped link in a
        // chat goes to the browser instead.
        assertEquals(external, main("https", "www.google.com"))
        assertEquals(load, main("https", "www.google.com", signIn = true))
        assertEquals(external, main("https", "evil.example"))
        assertEquals(external, main("https", "evil.example", signIn = true))
        // An https login hop loads; the same host over http is not a hop
        // (the caller only sets loginHop for https) and leaves the app.
        assertEquals(load, main("https", "accounts.youtube.com", hop = true))
        assertEquals(external, main("http", "accounts.youtube.com"))
        assertEquals(block, main("https", null))
    }

    @Test
    fun mainFrameSchemes() {
        fun main(scheme: String?, host: String? = null) =
            NavigationPolicy.decideMainFrameParts(scheme, host, false, false)

        assertEquals(external, main("mailto"))
        assertEquals(external, main("tel"))
        // intent: names an arbitrary app component to launch; a page
        // link never gets to choose one.
        assertEquals(block, main("intent", "chatgpt.com"))
        assertEquals(external, main("sms"))
        assertEquals(external, main("geo"))
        assertEquals(external, main("market", "details"))
        assertEquals(load, main("blob"))
        assertEquals(load, main("data"))
        assertEquals(load, main("about"))
        assertEquals(load, main("javascript"))
        assertEquals(load, main(null))
        // Local files and unrecognised schemes never load in place of
        // the chat, whatever host they claim.
        assertEquals(block, main("file", "chatgpt.com"))
        assertEquals(block, main("content", "chatgpt.com"))
        assertEquals(block, main("chrome", "settings"))
        assertEquals(block, main("view-source"))
        assertEquals(block, main("some-app-scheme", "chatgpt.com"))
    }

    @Test
    fun frameSchemesAreCheckedNotJustTheHost() {
        fun frame(scheme: String?, host: String? = null, hop: Boolean = false) =
            NavigationPolicy.decideFrameParts(scheme, host, hop)

        assertEquals(load, frame("https", "chatgpt.com"))
        assertEquals(load, frame("https", "www.gstatic.com"))
        assertEquals(load, frame("https", "accounts.youtube.com", hop = true))
        assertEquals(external, frame("https", "evil.example"))
        assertEquals(block, frame("https", null))
        // Generated-content frames (the embedded panel) still load.
        assertEquals(load, frame("blob"))
        assertEquals(load, frame("data"))
        assertEquals(load, frame("about"))
        // The hole this closes: an allowed-looking host used to make
        // these load, and intent/tel/market frames launched other apps
        // with no user gesture.
        assertEquals(block, frame("file", "chatgpt.com"))
        assertEquals(block, frame("content", "chatgpt.com"))
        assertEquals(block, frame("intent", "chatgpt.com"))
        assertEquals(block, frame("tel"))
        assertEquals(block, frame("mailto"))
        assertEquals(block, frame("market", "details"))
        assertEquals(block, frame("chrome", "settings"))
    }
}
