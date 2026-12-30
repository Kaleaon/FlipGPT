package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * NFC screen, kept pure so it can be
 * JVM-tested.
 *
 * Tapping phones together to share a
 * chat link, or pairing a headset for
 * voice chat by tap, needs NFC switched
 * on, and that switch meant digging
 * through the phone Settings app on a
 * keypad. The NFC screen is the first
 * choice; the wider wireless settings
 * are next, and the top of the phone
 * settings is the last fallback for
 * phones that offer neither directly.
 */
object NfcSettingsLink {

    /** Settings.ACTION_NFC_SETTINGS. */
    const val ACTION_NFC_SETTINGS =
        "android.settings.NFC_SETTINGS"

    /** Settings.ACTION_WIRELESS_SETTINGS. */
    const val ACTION_WIRELESS_SETTINGS =
        "android.settings.WIRELESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_NFC_SETTINGS,
        ACTION_WIRELESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
