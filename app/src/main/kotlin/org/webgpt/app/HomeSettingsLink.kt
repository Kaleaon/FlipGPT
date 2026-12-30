package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * home screen settings, kept pure so
 * it can be JVM-tested.
 *
 * FlipGPT can sit on the home screen
 * as a widget or shortcut, but which
 * home app the phone uses decides
 * whether either can be placed or
 * reached at all, and a home app that
 * hides them leaves FlipGPT looking
 * broken. Changing it meant digging
 * through the phone Settings app on a
 * keypad. The home screen settings
 * are the first choice; the default
 * apps screen (where the home app is
 * picked on many phones) is next, and
 * the top of the phone settings is
 * the last fallback for phones that
 * offer neither directly.
 */
object HomeSettingsLink {

    /** Settings.ACTION_HOME_SETTINGS. */
    const val ACTION_HOME_SETTINGS =
        "android.settings.HOME_SETTINGS"

    /** Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS. */
    const val ACTION_MANAGE_DEFAULT_APPS_SETTINGS =
        "android.settings.MANAGE_DEFAULT_APPS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_HOME_SETTINGS,
        ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
        ACTION_SETTINGS,
    )
}
