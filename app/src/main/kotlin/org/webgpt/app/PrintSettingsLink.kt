package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * printing settings, kept pure so it can
 * be JVM-tested.
 *
 * Print chat hands the conversation to the
 * phone print service, so a printer service
 * left off (or never set up) leaves nothing
 * to print to while everything else looks
 * fine. That switch lives on the phone
 * printing screen. Reaching it meant digging
 * through the phone Settings app on a keypad.
 * The printing screen is the first choice;
 * the top of the phone settings is the
 * fallback for phones that do not offer it
 * directly.
 */
object PrintSettingsLink {

    /** Settings.ACTION_PRINT_SETTINGS. */
    const val ACTION_PRINT_SETTINGS =
        "android.settings.ACTION_PRINT_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_PRINT_SETTINGS,
        ACTION_SETTINGS,
    )
}
