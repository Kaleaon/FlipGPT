package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone Wi-Fi settings,
 * kept pure so it can be JVM-tested.
 *
 * ChatGPT is a web page, so with no connection there is
 * no chat — yet reconnecting meant leaving FlipGPT and
 * digging through the phone Settings app on a keypad.
 * The Wi-Fi screen is the first choice; phones that do
 * not offer it fall back to the wider network settings,
 * then the top of the phone settings, where a connection
 * can still be reached.
 */
object WifiSettingsLink {

    /** Settings.ACTION_WIFI_SETTINGS. */
    const val ACTION_WIFI_SETTINGS =
        "android.settings.WIFI_SETTINGS"

    /** Settings.ACTION_WIRELESS_SETTINGS. */
    const val ACTION_WIRELESS_SETTINGS =
        "android.settings.WIRELESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_WIFI_SETTINGS,
        ACTION_WIRELESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
