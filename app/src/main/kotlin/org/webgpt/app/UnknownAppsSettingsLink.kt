package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * install-unknown-apps settings, kept pure
 * so it can be JVM-tested.
 *
 * FlipGPT updates itself from GitHub, and
 * Android only lets it install that update
 * while FlipGPT is allowed to install
 * unknown apps. That switch could only be
 * reached mid-update, when the updater
 * sent the user there; checking or turning
 * it off afterwards meant digging through
 * the phone Settings app on a keypad. The
 * per-app screen is the first choice (the
 * caller names FlipGPT's own package, so
 * it lands on FlipGPT's switch, not the
 * list of every app); the top of the phone
 * settings is the fallback for phones that
 * do not offer it directly.
 */
object UnknownAppsSettingsLink {

    /** Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES. */
    const val ACTION_MANAGE_UNKNOWN_APP_SOURCES =
        "android.settings.MANAGE_UNKNOWN_APP_SOURCES"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        ACTION_SETTINGS,
    )
}
