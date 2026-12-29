package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone account
 * sync settings, kept pure so it can be
 * JVM-tested.
 *
 * FlipGPT stays signed in through the phone
 * account, so sync left off can leave sign-in
 * stale while everything else looks fine.
 * Reaching that switch meant digging through
 * the phone Settings app on a keypad. The sync
 * screen is the first choice; the top of the
 * phone settings is the fallback, where it can
 * still be reached.
 */
object SyncSettingsLink {

    /** Settings.ACTION_SYNC_SETTINGS. */
    const val ACTION_SYNC_SETTINGS =
        "android.settings.SYNC_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_SYNC_SETTINGS,
        ACTION_SETTINGS,
    )
}
