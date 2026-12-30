package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * network operator settings, kept pure so
 * it can be JVM-tested.
 *
 * When the phone has no signal, picking
 * a network operator by hand is sometimes
 * the only way back online, yet reaching
 * that screen meant digging through the
 * phone Settings app on a keypad. The
 * network operator screen is the first
 * choice, the wider wireless settings
 * come next for phones that do not offer
 * it directly, and the top of the phone
 * settings is the last fallback.
 */
object NetworkOperatorSettingsLink {

    /** Settings.ACTION_NETWORK_OPERATOR_SETTINGS. */
    const val ACTION_NETWORK_OPERATOR_SETTINGS =
        "android.settings.NETWORK_OPERATOR_SETTINGS"

    /** Settings.ACTION_WIRELESS_SETTINGS. */
    const val ACTION_WIRELESS_SETTINGS =
        "android.settings.WIRELESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_NETWORK_OPERATOR_SETTINGS,
        ACTION_WIRELESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
