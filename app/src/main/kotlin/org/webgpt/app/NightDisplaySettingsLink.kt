package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * night-display (night light) screen,
 * kept pure so it can be JVM-tested.
 *
 * Reading a long reply after dark is
 * easier when the screen is not glaring
 * blue-white, yet reaching the night
 * light switch meant digging through
 * the phone Settings app on a keypad.
 * The night-display screen is the first
 * choice; the wider display settings
 * are next, and the top of the phone
 * settings is the last fallback for
 * phones that offer neither directly.
 */
object NightDisplaySettingsLink {

    /** Settings.ACTION_NIGHT_DISPLAY_SETTINGS. */
    const val ACTION_NIGHT_DISPLAY_SETTINGS =
        "android.settings.NIGHT_DISPLAY_SETTINGS"

    /** Settings.ACTION_DISPLAY_SETTINGS. */
    const val ACTION_DISPLAY_SETTINGS =
        "android.settings.DISPLAY_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_NIGHT_DISPLAY_SETTINGS,
        ACTION_DISPLAY_SETTINGS,
        ACTION_SETTINGS,
    )
}
