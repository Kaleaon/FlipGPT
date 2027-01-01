package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone Bluetooth
 * pairing settings, kept pure so it can be JVM-tested.
 *
 * A headset for voice chats or a Bluetooth keyboard
 * only works once paired, yet that screen meant
 * digging through the phone Settings app on a keypad.
 * The pairing screen is the first choice, then the
 * wider Bluetooth settings, then the top of the phone
 * settings, where pairing can still be reached on
 * phones that do not offer the direct screen.
 */
object PairingSettingsLink {

    /** Bluetooth pairing screen (no public Settings constant). */
    const val ACTION_PAIRING_SETTINGS =
        "android.settings.PAIRING_SETTINGS"

    /** Settings.ACTION_BLUETOOTH_SETTINGS. */
    const val ACTION_BLUETOOTH_SETTINGS =
        "android.settings.BLUETOOTH_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_PAIRING_SETTINGS,
        ACTION_BLUETOOTH_SETTINGS,
        ACTION_SETTINGS,
    )
}
