package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * cast screen, kept pure so it can be
 * JVM-tested.
 *
 * A long reply is easier to read on a
 * bigger screen than the 480x800 flip
 * display, and starting a cast meant
 * digging through the phone Settings
 * app on a keypad. The cast screen is
 * the first choice; the wider wireless
 * settings are next, and the top of
 * the phone settings is the last
 * fallback for phones that offer
 * neither directly.
 */
object CastSettingsLink {

    /** Settings.ACTION_CAST_SETTINGS. */
    const val ACTION_CAST_SETTINGS =
        "android.settings.CAST_SETTINGS"

    /** Settings.ACTION_WIRELESS_SETTINGS. */
    const val ACTION_WIRELESS_SETTINGS =
        "android.settings.WIRELESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_CAST_SETTINGS,
        ACTION_WIRELESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
