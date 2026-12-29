package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone battery settings,
 * kept pure so it can be JVM-tested.
 *
 * Keep screen on, voice mode and a long reply all draw
 * on a small flip-phone battery, and battery saver can
 * throttle the page in the background, yet checking the
 * charge or saver meant digging through the phone
 * Settings app on a keypad. The battery usage screen is
 * the first choice, then battery saver, then the top of
 * the phone settings, where battery can still be reached.
 */
object BatterySettingsLink {

    /** Settings.ACTION_POWER_USAGE_SUMMARY. */
    const val ACTION_POWER_USAGE_SUMMARY =
        "android.intent.action.POWER_USAGE_SUMMARY"

    /** Settings.ACTION_BATTERY_SAVER_SETTINGS. */
    const val ACTION_BATTERY_SAVER_SETTINGS =
        "android.settings.BATTERY_SAVER_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_POWER_USAGE_SUMMARY,
        ACTION_BATTERY_SAVER_SETTINGS,
        ACTION_SETTINGS,
    )
}
