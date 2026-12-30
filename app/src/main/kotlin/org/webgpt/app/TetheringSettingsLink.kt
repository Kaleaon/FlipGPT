package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * hotspot and tethering settings, kept
 * pure so it can be JVM-tested.
 *
 * FlipGPT needs the phone connection,
 * and that same connection is what a
 * hotspot shares with a computer or
 * tablet nearby, yet turning the
 * hotspot on or off meant digging
 * through the phone Settings app on a
 * keypad. The tethering screen is the
 * first choice; the wider network
 * settings are next, and the top of
 * the phone settings is the last
 * fallback for phones that offer
 * neither directly.
 */
object TetheringSettingsLink {

    /** Hotspot and tethering screen. */
    const val ACTION_TETHER_SETTINGS =
        "android.settings.TETHER_SETTINGS"

    /** Settings.ACTION_WIRELESS_SETTINGS. */
    const val ACTION_WIRELESS_SETTINGS =
        "android.settings.WIRELESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_TETHER_SETTINGS,
        ACTION_WIRELESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
