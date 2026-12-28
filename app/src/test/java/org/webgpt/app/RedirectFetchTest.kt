package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the redirect rules for native fetches: private headers
 * (site cookies, chat Referer) only re-ride a hop that stays on
 * the same host and service without dropping to plain http, and
 * only ordinary http(s) redirects are followed at all.
 */
class RedirectFetchTest {

    @Test
    fun privateHeadersStayOnTheSameHostAndService() {
        assertTrue(
            RedirectFetch.maySendPrivateHeaders(
                "https://chatgpt.com/backend/file", "https://chatgpt.com/other/file",
            ),
        )
        assertTrue(
            RedirectFetch.maySendPrivateHeaders(
                "https://CHATGPT.com./a", "https://chatgpt.com/b",
            ),
        )
        assertTrue(
            RedirectFetch.maySendPrivateHeaders(
                "https://chatgpt.com/a", "https://chatgpt.com:443/b",
            ),
        )
        // The plain http-to-https upgrade on the default ports.
        assertTrue(
            RedirectFetch.maySendPrivateHeaders(
                "http://chatgpt.com/a", "https://chatgpt.com/b",
            ),
        )
    }

    @Test
    fun privateHeadersNeverLeaveOrDowngrade() {
        // Another host, a subdomain, and a look-alike all refuse.
        assertFalse(
            RedirectFetch.maySendPrivateHeaders(
                "https://chatgpt.com/a", "https://elsewhere.example/b",
            ),
        )
        assertFalse(
            RedirectFetch.maySendPrivateHeaders(
                "https://chatgpt.com/a", "https://files.chatgpt.com/b",
            ),
        )
        assertFalse(
            RedirectFetch.maySendPrivateHeaders(
                "https://chatgpt.com/a", "https://chatgpt.com.evil.example/b",
            ),
        )
        // Userinfo does not make another host into this one.
        assertFalse(
            RedirectFetch.maySendPrivateHeaders(
                "https://chatgpt.com/a", "https://chatgpt.com@evil.example/b",
            ),
        )
        // https down to http, and another service on the same host.
        assertFalse(
            RedirectFetch.maySendPrivateHeaders(
                "https://chatgpt.com/a", "http://chatgpt.com/b",
            ),
        )
        assertFalse(
            RedirectFetch.maySendPrivateHeaders(
                "https://chatgpt.com/a", "https://chatgpt.com:8443/b",
            ),
        )
        assertFalse(
            RedirectFetch.maySendPrivateHeaders(
                "http://chatgpt.com:8080/a", "https://chatgpt.com/b",
            ),
        )
        assertFalse(RedirectFetch.maySendPrivateHeaders("not a url", "https://chatgpt.com/b"))
    }

    @Test
    fun ordinaryRedirectsResolve() {
        assertEquals(
            "https://chatgpt.com/new/file",
            RedirectFetch.nextUrl("https://chatgpt.com/old/file", 302, "/new/file", 0),
        )
        assertEquals(
            "https://cdn.example/file",
            RedirectFetch.nextUrl("https://chatgpt.com/old", 301, "//cdn.example/file", 0),
        )
        assertEquals(
            "https://chatgpt.com/a/b",
            RedirectFetch.nextUrl("https://chatgpt.com/a/old", 307, "b", 4),
        )
    }

    @Test
    fun unfollowableRedirectsStop() {
        val from = "https://chatgpt.com/old"
        // Not a redirect, no target, hop budget spent.
        assertNull(RedirectFetch.nextUrl(from, 200, "/new", 0))
        assertNull(RedirectFetch.nextUrl(from, 304, "/new", 0))
        assertNull(RedirectFetch.nextUrl(from, 302, null, 0))
        assertNull(RedirectFetch.nextUrl(from, 302, "  ", 0))
        assertNull(RedirectFetch.nextUrl(from, 302, "/new", RedirectFetch.MAX_REDIRECTS))
        // Targets that are not ordinary web addresses.
        assertNull(RedirectFetch.nextUrl(from, 302, "file:///etc/passwd", 0))
        assertNull(RedirectFetch.nextUrl(from, 302, "intent://scan/#Intent;scheme=zxing;end", 0))
        assertNull(RedirectFetch.nextUrl(from, 302, "https:///no-host", 0))
        // The updater's https-only rule refuses the downgrade hop.
        assertNull(RedirectFetch.nextUrl(from, 302, "http://chatgpt.com/new", 0, httpsOnly = true))
        assertEquals(
            "https://storage.example/apk",
            RedirectFetch.nextUrl(from, 302, "https://storage.example/apk", 0, httpsOnly = true),
        )
    }
}
