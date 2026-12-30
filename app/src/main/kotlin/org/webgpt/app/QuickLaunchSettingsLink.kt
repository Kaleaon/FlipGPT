package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * quick-launch key screen, kept pure
 * so it can be JVM-tested.
 *
 * On a keypad phone, holding a key to
 * jump straight to an app is worth
 * setting up, yet reaching that screen
 * meant digging through the phone
 * Settings app on a keypad. The
 * quick-launch screen is the first
 * choice; the wider keyboard settings
 * are next, and the top of the phone
 * settings is the last fallback for
 * phones that offer neither directly.
 */
object QuickLaunchSettingsLink {

    /** Settings.ACTION_QUICK_LAUNCH_SETTINGS. */
    const val ACTION_QUICK_LAUNCH_SETTINGS =
        "android.settings.QUICK_LAUNCH_SETTINGS"

    /** Settings.ACTION_INPUT_METHOD_SETTINGS. */
    const val ACTION_INPUT_METHOD_SETTINGS =
        "android.settings.INPUT_METHOD_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_QUICK_LAUNCH_SETTINGS,
        ACTION_INPUT_METHOD_SETTINGS,
        ACTION_SETTINGS,
    )
}
