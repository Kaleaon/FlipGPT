package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * screensaver (dream) screen, kept pure
 * so it can be JVM-tested.
 *
 * A flip phone left open while charging
 * can show a screensaver instead of a
 * glaring chat, yet reaching that switch
 * meant digging through the phone
 * Settings app on a keypad. The
 * screensaver screen is the first
 * choice; the wider display settings are
 * next, and the top of the phone
 * settings is the last fallback for
 * phones that offer neither directly.
 */
object DreamSettingsLink {

    /** Settings.ACTION_DREAM_SETTINGS. */
    const val ACTION_DREAM_SETTINGS =
        "android.settings.DREAM_SETTINGS"

    /** Settings.ACTION_DISPLAY_SETTINGS. */
    const val ACTION_DISPLAY_SETTINGS =
        "android.settings.DISPLAY_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_DREAM_SETTINGS,
        ACTION_DISPLAY_SETTINGS,
        ACTION_SETTINGS,
    )
}
