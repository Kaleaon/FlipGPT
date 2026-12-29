package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone airplane
 * mode settings, kept pure so it can be JVM-tested.
 *
 * FlipGPT is a web page in a wrapper: airplane
 * mode left on after a trip or a pocket press
 * means no chat at all, and it looks exactly
 * like the page being broken. Reaching that
 * switch meant digging through the phone
 * Settings app on a keypad. The airplane mode
 * screen is the first choice; the top of the
 * phone settings is the fallback, where it can
 * still be reached.
 */
object AirplaneModeSettingsLink {

    /** Settings.ACTION_AIRPLANE_MODE_SETTINGS. */
    const val ACTION_AIRPLANE_MODE_SETTINGS =
        "android.settings.AIRPLANE_MODE_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_AIRPLANE_MODE_SETTINGS,
        ACTION_SETTINGS,
    )
}
