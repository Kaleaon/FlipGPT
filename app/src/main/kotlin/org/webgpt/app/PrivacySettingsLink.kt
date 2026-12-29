package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone privacy
 * settings, kept pure so it can be JVM-tested.
 *
 * Which apps may use the microphone, camera and
 * location — the permissions a chat page can ask
 * for — is decided on the phone privacy screen.
 * Reaching it meant digging through the phone
 * Settings app on a keypad. The privacy screen is
 * the first choice; the top of the phone settings
 * is the fallback, where it can still be reached.
 */
object PrivacySettingsLink {

    /** Settings.ACTION_PRIVACY_SETTINGS. */
    const val ACTION_PRIVACY_SETTINGS =
        "android.settings.PRIVACY_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_PRIVACY_SETTINGS,
        ACTION_SETTINGS,
    )
}
