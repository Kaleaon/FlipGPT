package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone sound settings,
 * kept pure so it can be JVM-tested.
 *
 * Voice mode, reading replies aloud and the buzz when a
 * reply finishes all depend on the phone sound settings,
 * but changing the volume or vibration meant leaving
 * FlipGPT and digging through the phone Settings app on
 * a keypad. The sound screen is the first choice; phones
 * that do not offer it fall back to the top of the phone
 * settings, where sound can still be reached.
 */
object SoundSettingsLink {

    /** Settings.ACTION_SOUND_SETTINGS. */
    const val ACTION_SOUND_SETTINGS =
        "android.settings.SOUND_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_SOUND_SETTINGS,
        ACTION_SETTINGS,
    )
}
