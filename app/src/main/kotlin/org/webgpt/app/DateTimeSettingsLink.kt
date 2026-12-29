package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone date and time
 * settings, kept pure so it can be JVM-tested.
 *
 * A wrong clock or time zone can break sign-in and secure
 * connections to ChatGPT, yet fixing it meant digging
 * through the phone Settings app on a keypad. The date
 * and time screen is the first choice; the top of the
 * phone settings is the fallback, where it can still be
 * reached.
 */
object DateTimeSettingsLink {

    /** Settings.ACTION_DATE_SETTINGS. */
    const val ACTION_DATE_SETTINGS =
        "android.settings.DATE_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_DATE_SETTINGS,
        ACTION_SETTINGS,
    )
}
