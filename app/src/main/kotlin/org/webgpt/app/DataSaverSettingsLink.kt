package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone Data Saver
 * settings, kept pure so it can be JVM-tested.
 *
 * On a metered flip-phone plan, Data Saver is what
 * stops other apps spending the allowance in the
 * background while a chat loads. Reaching that screen
 * meant digging through the phone Settings app on a
 * keypad. The Data Saver screen is the first choice;
 * the top of the phone settings is the fallback, where
 * it can still be reached on phones that do not offer
 * the direct screen.
 */
object DataSaverSettingsLink {

    /** Data Saver screen (no public Settings constant). */
    const val ACTION_DATA_SAVER_SETTINGS =
        "android.settings.DATA_SAVER_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_DATA_SAVER_SETTINGS,
        ACTION_SETTINGS,
    )
}
