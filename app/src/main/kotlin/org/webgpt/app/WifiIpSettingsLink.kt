package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone Wi-Fi IP
 * settings, kept pure so it can be JVM-tested.
 *
 * A Wi-Fi network that needs a fixed address, gateway
 * or DNS server set by hand only works once those are
 * entered on the phone Wi-Fi IP screen. Reaching that
 * screen meant digging through the phone Settings app
 * on a keypad. The Wi-Fi IP screen is the first choice;
 * the top of the phone settings is the fallback, where
 * it can still be reached.
 */
object WifiIpSettingsLink {

    /** Settings.ACTION_WIFI_IP_SETTINGS. */
    const val ACTION_WIFI_IP_SETTINGS =
        "android.settings.WIFI_IP_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_WIFI_IP_SETTINGS,
        ACTION_SETTINGS,
    )
}
