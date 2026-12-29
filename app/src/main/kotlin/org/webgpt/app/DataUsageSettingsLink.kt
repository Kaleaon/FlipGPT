package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone data
 * usage settings, kept pure so it can be
 * JVM-tested.
 *
 * On a metered plan a chat page that will not
 * load may simply have run into the data limit,
 * and the usage screen is where that shows.
 * Reaching it meant digging through the phone
 * Settings app on a keypad. The data usage
 * screen is the first choice; the top of the
 * phone settings is the fallback, where it can
 * still be reached.
 */
object DataUsageSettingsLink {

    /** Settings.ACTION_DATA_USAGE_SETTINGS. */
    const val ACTION_DATA_USAGE_SETTINGS =
        "android.settings.DATA_USAGE_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_DATA_USAGE_SETTINGS,
        ACTION_SETTINGS,
    )
}
