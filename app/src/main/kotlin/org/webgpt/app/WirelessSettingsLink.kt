package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * wireless settings, kept pure so it can
 * be JVM-tested.
 *
 * FlipGPT lives or dies by its
 * connection: when a chat will not load,
 * the switches worth checking first are
 * the wireless ones (Wi-Fi, mobile data,
 * airplane mode), yet reaching them
 * meant digging through the phone
 * Settings app on a keypad. The wireless
 * settings screen is the first choice,
 * and the top of the phone settings is
 * the fallback for phones that do not
 * offer it directly.
 */
object WirelessSettingsLink {

    /** Settings.ACTION_WIRELESS_SETTINGS. */
    const val ACTION_WIRELESS_SETTINGS =
        "android.settings.WIRELESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_WIRELESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
