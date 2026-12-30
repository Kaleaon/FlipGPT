package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * lock screen setup, kept pure so it
 * can be JVM-tested.
 *
 * Chats stay signed in on this phone,
 * so a lock on the phone itself is
 * what keeps them private when it is
 * left lying around, yet reaching that
 * setup meant digging through the
 * phone Settings app on a keypad. The
 * set-a-new-lock screen is the first
 * choice; the wider security settings
 * are next, and the top of the phone
 * settings is the last fallback for
 * phones that offer neither directly.
 */
object PhoneLockSettingsLink {

    /** DevicePolicyManager.ACTION_SET_NEW_PASSWORD. */
    const val ACTION_SET_NEW_PASSWORD =
        "android.app.action.SET_NEW_PASSWORD"

    /** Settings.ACTION_SECURITY_SETTINGS. */
    const val ACTION_SECURITY_SETTINGS =
        "android.settings.SECURITY_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_SET_NEW_PASSWORD,
        ACTION_SECURITY_SETTINGS,
        ACTION_SETTINGS,
    )
}
