package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone mobile network
 * settings, kept pure so it can be JVM-tested.
 *
 * Wi-Fi is not the only connection a flip phone has:
 * away from a router, ChatGPT rides on mobile data, and
 * a chat that will not load may mean mobile data is off
 * or roaming is blocked. Checking that meant leaving
 * FlipGPT and digging through the phone Settings app on
 * a keypad. The mobile network screen is the first
 * choice; phones that do not offer it fall back to the
 * wider network settings, then the top of the phone
 * settings, where mobile data can still be reached.
 */
object MobileNetworkSettingsLink {

    /** Settings.ACTION_DATA_ROAMING_SETTINGS. */
    const val ACTION_DATA_ROAMING_SETTINGS =
        "android.settings.DATA_ROAMING_SETTINGS"

    /** Settings.ACTION_WIRELESS_SETTINGS. */
    const val ACTION_WIRELESS_SETTINGS =
        "android.settings.WIRELESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_DATA_ROAMING_SETTINGS,
        ACTION_WIRELESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
