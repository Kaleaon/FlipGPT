package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * default apps settings, kept pure so it can
 * be JVM-tested.
 *
 * A link in a reply, or a file shared out of
 * a chat, opens in whichever app the phone
 * has set as the default for it. If that is
 * the wrong browser, or no default is set and
 * a chooser keeps appearing on a keypad, it
 * is fixed on the phone default apps screen.
 * Reaching it meant digging through the
 * phone Settings app on a keypad. The
 * default apps screen is the first choice;
 * the top of the phone settings is the
 * fallback for phones that do not offer it
 * directly.
 */
object DefaultAppsSettingsLink {

    /** Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS. */
    const val ACTION_MANAGE_DEFAULT_APPS_SETTINGS =
        "android.settings.MANAGE_DEFAULT_APPS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
        ACTION_SETTINGS,
    )
}
