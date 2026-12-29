package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone VPN
 * settings, kept pure so it can be JVM-tested.
 *
 * A VPN left on (or one that has dropped) can
 * stop chats loading while everything else
 * looks fine, and the switch lives on the
 * phone VPN screen. Reaching it meant digging
 * through the phone Settings app on a keypad.
 * The VPN screen is the first choice; the top
 * of the phone settings is the fallback, where
 * it can still be reached.
 */
object VpnSettingsLink {

    /** Settings.ACTION_VPN_SETTINGS. */
    const val ACTION_VPN_SETTINGS =
        "android.net.vpn.SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_VPN_SETTINGS,
        ACTION_SETTINGS,
    )
}
