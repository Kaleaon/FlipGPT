package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * add-account screen, kept pure so it
 * can be JVM-tested.
 *
 * Signing in to ChatGPT with Google is
 * easier when that Google account is
 * already on the phone, and adding it
 * meant digging through the phone
 * Settings app on a keypad. The
 * add-account screen is the first
 * choice; the accounts and sync screen
 * is next, and the top of the phone
 * settings is the last fallback for
 * phones that offer neither directly.
 */
object AddAccountSettingsLink {

    /** Settings.ACTION_ADD_ACCOUNT. */
    const val ACTION_ADD_ACCOUNT =
        "android.settings.ADD_ACCOUNT_SETTINGS"

    /** Settings.ACTION_SYNC_SETTINGS. */
    const val ACTION_SYNC_SETTINGS =
        "android.settings.SYNC_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_ADD_ACCOUNT,
        ACTION_SYNC_SETTINGS,
        ACTION_SETTINGS,
    )
}
