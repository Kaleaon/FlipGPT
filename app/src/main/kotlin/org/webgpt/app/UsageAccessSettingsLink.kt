package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * usage-access settings, kept pure so it
 * can be JVM-tested.
 *
 * A helper that watches which apps are in
 * use (a focus timer, a screen-time
 * counter) only works once it is granted
 * usage access. Granting that meant
 * digging through the phone Settings app
 * on a keypad. The usage-access screen is
 * the first choice; the top of the phone
 * settings is the fallback, where it can
 * still be reached. FlipGPT itself never
 * asks for this access.
 */
object UsageAccessSettingsLink {

    /** Settings.ACTION_USAGE_ACCESS_SETTINGS. */
    const val ACTION_USAGE_ACCESS_SETTINGS =
        "android.settings.USAGE_ACCESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_USAGE_ACCESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
