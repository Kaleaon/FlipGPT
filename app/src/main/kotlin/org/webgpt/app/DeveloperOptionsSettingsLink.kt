package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * developer options, kept pure so it
 * can be JVM-tested.
 *
 * FlipGPT is a WebView client, so when
 * a page misbehaves the useful switches
 * (WebView debugging, USB debugging for
 * inspecting the page from a computer)
 * live in developer options, yet that
 * screen is hidden until it is unlocked
 * and reaching it meant digging through
 * the phone Settings app on a keypad.
 * Developer options are the first
 * choice; the about phone screen (where
 * the build number that unlocks them
 * lives) is next, and the top of the
 * phone settings is the last fallback
 * for phones that offer neither
 * directly.
 */
object DeveloperOptionsSettingsLink {

    /** Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS. */
    const val ACTION_APPLICATION_DEVELOPMENT_SETTINGS =
        "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"

    /** Settings.ACTION_DEVICE_INFO_SETTINGS. */
    const val ACTION_DEVICE_INFO_SETTINGS =
        "android.settings.DEVICE_INFO_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        ACTION_DEVICE_INFO_SETTINGS,
        ACTION_SETTINGS,
    )
}
