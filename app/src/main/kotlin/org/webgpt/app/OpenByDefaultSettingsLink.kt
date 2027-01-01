package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone open-by-default
 * settings, kept pure so it can be JVM-tested.
 *
 * ChatGPT links from other apps can open in FlipGPT,
 * yet choosing whether they should meant digging
 * through the phone Settings app on a keypad. The
 * per-app open-by-default screen is the first choice
 * (it needs this app's package name in the intent
 * data, added by the caller), then the phone-wide
 * default-apps settings, then the top of the phone
 * settings, where the choice can still be reached on
 * phones that do not offer the per-app screen.
 */
object OpenByDefaultSettingsLink {

    /** Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS. */
    const val ACTION_APP_OPEN_BY_DEFAULT_SETTINGS =
        "android.settings.APP_OPEN_BY_DEFAULT_SETTINGS"

    /** Settings.ACTION_MANAGE_DEFAULT_APP_SETTINGS. */
    const val ACTION_MANAGE_DEFAULT_APP_SETTINGS =
        "android.settings.MANAGE_DEFAULT_APP_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
        ACTION_MANAGE_DEFAULT_APP_SETTINGS,
        ACTION_SETTINGS,
    )

    /** Only the per-app screen takes a package data URI. */
    fun needsPackageData(action: String): Boolean =
        action == ACTION_APP_OPEN_BY_DEFAULT_SETTINGS
}
