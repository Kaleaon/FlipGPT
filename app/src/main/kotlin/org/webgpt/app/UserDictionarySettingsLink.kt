package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone user
 * dictionary settings, kept pure so it can be
 * JVM-tested.
 *
 * Typing a chat message on a keypad leans on
 * the words the phone has learned: names and
 * terms the suggestions keep missing, or a
 * wrong word learned by accident, live in the
 * user dictionary. Reaching that list meant
 * digging through the phone Settings app on a
 * keypad. The user dictionary screen is the
 * first choice; the top of the phone settings
 * is the fallback, where it can still be
 * reached.
 */
object UserDictionarySettingsLink {

    /** Settings.ACTION_USER_DICTIONARY_SETTINGS. */
    const val ACTION_USER_DICTIONARY_SETTINGS =
        "android.settings.USER_DICTIONARY_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_USER_DICTIONARY_SETTINGS,
        ACTION_SETTINGS,
    )
}
