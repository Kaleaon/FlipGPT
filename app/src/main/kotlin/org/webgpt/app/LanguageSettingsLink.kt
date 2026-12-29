package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone language
 * settings, kept pure so it can be JVM-tested.
 *
 * The phone language steers the page, the keyboard
 * suggestions and the voice that reads replies aloud,
 * yet changing it meant digging through the phone
 * Settings app on a keypad. The language screen is the
 * first choice; the top of the phone settings is the
 * fallback, where it can still be reached.
 */
object LanguageSettingsLink {

    /** Settings.ACTION_LOCALE_SETTINGS. */
    const val ACTION_LOCALE_SETTINGS =
        "android.settings.LOCALE_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_LOCALE_SETTINGS,
        ACTION_SETTINGS,
    )
}
