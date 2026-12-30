package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * battery optimization settings, kept
 * pure so it can be JVM-tested.
 *
 * Battery optimization can put FlipGPT
 * to sleep in the background, so a long
 * reply stops loading or the
 * reply-finished buzz never fires while
 * everything in FlipGPT looks switched
 * on. Exempting FlipGPT meant digging
 * through the phone Settings app on a
 * keypad. The battery optimization
 * screen is the first choice; the
 * battery saver screen (where the same
 * controls live on many phones) is
 * next, and the top of the phone
 * settings is the last fallback for
 * phones that offer neither directly.
 */
object BatteryOptimizationSettingsLink {

    /** Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS. */
    const val ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS =
        "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"

    /** Settings.ACTION_BATTERY_SAVER_SETTINGS. */
    const val ACTION_BATTERY_SAVER_SETTINGS =
        "android.settings.BATTERY_SAVER_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
        ACTION_BATTERY_SAVER_SETTINGS,
        ACTION_SETTINGS,
    )
}
