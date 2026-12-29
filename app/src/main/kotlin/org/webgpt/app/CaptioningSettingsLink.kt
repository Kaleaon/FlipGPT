package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone caption
 * settings, kept pure so it can be JVM-tested.
 *
 * A spoken or video reply is only as readable
 * as the captions under it, and caption size
 * and style are decided on the phone caption
 * screen. Reaching it meant digging through
 * the phone Settings app on a keypad. The
 * caption screen is the first choice; the top
 * of the phone settings is the fallback, where
 * it can still be reached.
 */
object CaptioningSettingsLink {

    /** Settings.ACTION_CAPTIONING_SETTINGS. */
    const val ACTION_CAPTIONING_SETTINGS =
        "android.settings.CAPTIONING_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_CAPTIONING_SETTINGS,
        ACTION_SETTINGS,
    )
}
