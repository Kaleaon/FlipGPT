package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * voice-input settings, kept pure so it
 * can be JVM-tested.
 *
 * Voice mode talks through the phone voice
 * input service, so a missing service or a
 * wrong language is fixed on that screen,
 * yet reaching it meant digging through
 * the phone Settings app on a keypad. The
 * voice-input screen is the first choice;
 * the keyboard/input-method screen (where
 * voice input lives on many phones) is
 * next, and the top of the phone settings
 * is the last fallback for phones that
 * offer neither directly.
 */
object VoiceInputSettingsLink {

    /** Settings.ACTION_VOICE_INPUT_SETTINGS. */
    const val ACTION_VOICE_INPUT_SETTINGS =
        "android.settings.VOICE_INPUT_SETTINGS"

    /** Settings.ACTION_INPUT_METHOD_SETTINGS. */
    const val ACTION_INPUT_METHOD_SETTINGS =
        "android.settings.INPUT_METHOD_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_VOICE_INPUT_SETTINGS,
        ACTION_INPUT_METHOD_SETTINGS,
        ACTION_SETTINGS,
    )
}
