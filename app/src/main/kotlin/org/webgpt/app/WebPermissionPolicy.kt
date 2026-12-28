package org.webgpt.app

/**
 * Which page origins may be granted the camera and microphone.
 * Plain Kotlin, so the rule can be checked without Android.
 *
 * The host alone is not the origin: a plain-http page on a site host
 * is not the secure site, and neither is another service answering
 * on the same host at a different port. Only an https origin on a
 * site host (see [SiteConfig.SITE_HOSTS]) at the default port counts.
 */
internal object WebPermissionPolicy {

    /**
     * @param scheme the origin's scheme, as reported by the WebView
     * @param host the origin's host
     * @param port the origin's port, or -1 when it carries none
     */
    fun isTrustedOrigin(scheme: String?, host: String?, port: Int): Boolean =
        scheme.equals("https", ignoreCase = true) &&
            (port == -1 || port == 443) &&
            NavigationPolicy.isSiteHost(host)
}
