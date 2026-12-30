package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * call settings, kept pure so it can be
 * JVM-tested.
 *
 * Voice chat and the Call key sit
 * alongside ordinary phone calls, so
 * call waiting, forwarding or voicemail
 * options can decide whether a call
 * interrupts a chat, yet reaching that
 * screen meant digging through the
 * phone Settings app on a keypad. The
 * call settings screen is the first
 * choice; the wider network settings
 * are next, and the top of the phone
 * settings is the last fallback for
 * phones that offer neither directly.
 */
object CallSettingsLink {

    /** Settings.ACTION_CALL_SETTINGS. */
    const val ACTION_CALL_SETTINGS =
        "android.settings.CALL_SETTINGS"

    /** Settings.ACTION_WIRELESS_SETTINGS. */
    const val ACTION_WIRELESS_SETTINGS =
        "android.settings.WIRELESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_CALL_SETTINGS,
        ACTION_WIRELESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
