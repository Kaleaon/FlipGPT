package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * search settings, kept pure so it can
 * be JVM-tested.
 *
 * On a keypad phone, typing a few
 * letters to find an app or a setting
 * beats stepping through long lists,
 * yet choosing what the phone search
 * covers meant digging through the
 * phone Settings app. The search
 * settings screen is the first choice,
 * and the top of the phone settings is
 * the fallback for phones that do not
 * offer it directly.
 */
object SearchSettingsLink {

    /** Settings.ACTION_SEARCH_SETTINGS. */
    const val ACTION_SEARCH_SETTINGS =
        "android.settings.SEARCH_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_SEARCH_SETTINGS,
        ACTION_SETTINGS,
    )
}
