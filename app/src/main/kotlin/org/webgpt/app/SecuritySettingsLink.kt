package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone security
 * settings, kept pure so it can be JVM-tested.
 *
 * FlipGPT stays signed in, so the screen lock is what
 * guards the chat when the phone is picked up, and the
 * permission to install app updates lives on the same
 * phone screen. Both meant digging through the phone
 * Settings app on a keypad. The security screen is the
 * first choice; the top of the phone settings is the
 * fallback, where it can still be reached.
 */
object SecuritySettingsLink {

    /** Settings.ACTION_SECURITY_SETTINGS. */
    const val ACTION_SECURITY_SETTINGS =
        "android.settings.SECURITY_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_SECURITY_SETTINGS,
        ACTION_SETTINGS,
    )
}
