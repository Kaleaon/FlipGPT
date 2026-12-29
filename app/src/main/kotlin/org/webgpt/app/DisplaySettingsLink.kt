package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone display settings,
 * kept pure so it can be JVM-tested.
 *
 * Reading a long reply on a small screen depends on the
 * phone brightness and how soon the screen sleeps, but
 * changing either meant leaving FlipGPT and digging
 * through the phone Settings app on a keypad. The display
 * screen is the first choice; phones that do not offer it
 * fall back to the top of the phone settings, where
 * display can still be reached.
 */
object DisplaySettingsLink {

    /** Settings.ACTION_DISPLAY_SETTINGS. */
    const val ACTION_DISPLAY_SETTINGS =
        "android.settings.DISPLAY_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_DISPLAY_SETTINGS,
        ACTION_SETTINGS,
    )
}
