package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * WebView settings, kept pure so it can be
 * JVM-tested.
 *
 * Every chat renders inside the phone
 * WebView, so a stale or broken provider can
 * leave pages blank while the rest of the
 * phone looks fine. Reaching that screen
 * meant digging through the phone Settings
 * app on a keypad. The WebView screen is the
 * first choice; the top of the phone settings
 * is the fallback for phones that do not
 * offer it directly.
 */
object WebViewSettingsLink {

    /** Settings.ACTION_WEBVIEW_SETTINGS. */
    const val ACTION_WEBVIEW_SETTINGS =
        "android.settings.WEBVIEW_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_WEBVIEW_SETTINGS,
        ACTION_SETTINGS,
    )
}
