package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * all-apps list, kept pure so it can be
 * JVM-tested.
 *
 * FlipGPT renders through whichever
 * WebView provider the phone offers, so
 * when a page misbehaves the fix is
 * often clearing that provider's cache
 * or data from its entry in the
 * all-apps list, yet reaching that list
 * meant digging through the phone
 * Settings app on a keypad. The
 * all-apps list is the first choice;
 * the apps screen is next, and the top
 * of the phone settings is the last
 * fallback for phones that offer
 * neither directly.
 */
object AllAppsSettingsLink {

    /** Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS. */
    const val ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS =
        "android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS"

    /** Settings.ACTION_APPLICATION_SETTINGS. */
    const val ACTION_APPLICATION_SETTINGS =
        "android.settings.APPLICATION_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS,
        ACTION_APPLICATION_SETTINGS,
        ACTION_SETTINGS,
    )
}
