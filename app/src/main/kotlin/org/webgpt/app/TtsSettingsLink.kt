package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * text-to-speech settings, kept pure so it can
 * be JVM-tested.
 *
 * Read reply aloud speaks with the phone
 * voice, so a missing voice or a wrong speed
 * is fixed on that screen. Reaching it meant
 * digging through the phone Settings app on a
 * keypad. The text-to-speech screen is the
 * first choice; accessibility is next, since
 * that is where the voice lives on many
 * phones; the top of the phone settings is
 * the last fallback.
 */
object TtsSettingsLink {

    /** Settings.ACTION_TTS_SETTINGS. */
    const val ACTION_TTS_SETTINGS =
        "com.android.settings.TTS_SETTINGS"

    /** Settings.ACTION_ACCESSIBILITY_SETTINGS. */
    const val ACTION_ACCESSIBILITY_SETTINGS =
        "android.settings.ACCESSIBILITY_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_TTS_SETTINGS,
        ACTION_ACCESSIBILITY_SETTINGS,
        ACTION_SETTINGS,
    )
}
