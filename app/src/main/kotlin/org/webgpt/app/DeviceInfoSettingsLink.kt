package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone about
 * settings, kept pure so it can be JVM-tested.
 *
 * The Android version, build and model shown on
 * the about screen are what a bug report or a
 * WebView question asks for first. Reaching it
 * meant digging through the phone Settings app
 * on a keypad. The about screen is the first
 * choice; the top of the phone settings is the
 * fallback, where it can still be reached.
 */
object DeviceInfoSettingsLink {

    /** Settings.ACTION_DEVICE_INFO_SETTINGS. */
    const val ACTION_DEVICE_INFO_SETTINGS =
        "android.settings.DEVICE_INFO_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_DEVICE_INFO_SETTINGS,
        ACTION_SETTINGS,
    )
}
