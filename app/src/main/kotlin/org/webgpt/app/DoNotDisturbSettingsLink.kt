package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * Do Not Disturb settings, kept pure so
 * it can be JVM-tested.
 *
 * The reply-finished buzz and read-aloud
 * only help if the phone lets them
 * through, and Do Not Disturb left on can
 * silence both while everything in
 * FlipGPT looks switched on. Fixing it
 * meant digging through the phone
 * Settings app on a keypad. The Do Not
 * Disturb access screen is the first
 * choice; the sound screen (where Do Not
 * Disturb lives on many phones) is next,
 * and the top of the phone settings is
 * the last fallback for phones that offer
 * neither directly.
 */
object DoNotDisturbSettingsLink {

    /** Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS. */
    const val ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS =
        "android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS"

    /** Settings.ACTION_SOUND_SETTINGS. */
    const val ACTION_SOUND_SETTINGS =
        "android.settings.SOUND_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
        ACTION_SOUND_SETTINGS,
        ACTION_SETTINGS,
    )
}
