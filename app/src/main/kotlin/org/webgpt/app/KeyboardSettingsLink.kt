package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone keyboard settings,
 * kept pure so it can be JVM-tested.
 *
 * Which keyboard (input method) is enabled and current
 * decides whether keypad typing sends letters or raw
 * digits into a chat, yet changing it meant leaving
 * FlipGPT and digging through the phone Settings app on
 * a keypad. The keyboard screen is the first choice;
 * phones that do not offer it fall back to the top of
 * the phone settings, where it can still be reached.
 */
object KeyboardSettingsLink {

    /** Settings.ACTION_INPUT_METHOD_SETTINGS. */
    const val ACTION_INPUT_METHOD_SETTINGS =
        "android.settings.INPUT_METHOD_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> =
        listOf(ACTION_INPUT_METHOD_SETTINGS, ACTION_SETTINGS)
}
