package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins which origins may receive the camera and microphone: https
 * on a site host at the default port, and nothing else — a plain
 * http page or another service on the same host is not the site.
 */
class WebPermissionPolicyTest {

    @Test
    fun httpsSiteOriginsAreTrusted() {
        assertTrue(WebPermissionPolicy.isTrustedOrigin("https", "chatgpt.com", -1))
        assertTrue(WebPermissionPolicy.isTrustedOrigin("https", "chatgpt.com", 443))
        assertTrue(WebPermissionPolicy.isTrustedOrigin("https", "www.chatgpt.com", -1))
        assertTrue(WebPermissionPolicy.isTrustedOrigin("https", "auth.openai.com", -1))
        assertTrue(WebPermissionPolicy.isTrustedOrigin("HTTPS", "chatgpt.com", -1))
    }

    @Test
    fun insecureOrForeignOriginsAreRefused() {
        // Same host, wrong scheme: not the secure site.
        assertFalse(WebPermissionPolicy.isTrustedOrigin("http", "chatgpt.com", -1))
        assertFalse(WebPermissionPolicy.isTrustedOrigin("http", "chatgpt.com", 443))
        assertFalse(WebPermissionPolicy.isTrustedOrigin("file", "chatgpt.com", -1))
        assertFalse(WebPermissionPolicy.isTrustedOrigin(null, "chatgpt.com", -1))
        assertFalse(WebPermissionPolicy.isTrustedOrigin("", "chatgpt.com", -1))
        // Same host and scheme, another service's port.
        assertFalse(WebPermissionPolicy.isTrustedOrigin("https", "chatgpt.com", 8443))
        assertFalse(WebPermissionPolicy.isTrustedOrigin("https", "chatgpt.com", 80))
        assertFalse(WebPermissionPolicy.isTrustedOrigin("https", "chatgpt.com", 0))
        // Sign-in hosts and look-alikes never get the camera or mic.
        assertFalse(WebPermissionPolicy.isTrustedOrigin("https", "accounts.google.com", -1))
        assertFalse(WebPermissionPolicy.isTrustedOrigin("https", "chatgpt.com.evil.example", -1))
        assertFalse(WebPermissionPolicy.isTrustedOrigin("https", "evilchatgpt.com", -1))
        assertFalse(WebPermissionPolicy.isTrustedOrigin("https", null, -1))
        assertFalse(WebPermissionPolicy.isTrustedOrigin("https", "", -1))
    }
}
