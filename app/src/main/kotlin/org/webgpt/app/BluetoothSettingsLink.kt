package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone Bluetooth
 * settings, kept pure so it can be JVM-tested.
 *
 * Voice mode and reading replies aloud are easiest on a
 * headset, but pairing one meant leaving FlipGPT and
 * digging through the phone Settings app on a keypad.
 * The Bluetooth screen is the first choice; phones that
 * do not offer it fall back to the wider wireless
 * settings, then the top of the phone settings, where
 * Bluetooth can still be reached.
 */
object BluetoothSettingsLink {

    /** Settings.ACTION_BLUETOOTH_SETTINGS. */
    const val ACTION_BLUETOOTH_SETTINGS =
        "android.settings.BLUETOOTH_SETTINGS"

    /** Settings.ACTION_WIRELESS_SETTINGS. */
    const val ACTION_WIRELESS_SETTINGS =
        "android.settings.WIRELESS_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_BLUETOOTH_SETTINGS,
        ACTION_WIRELESS_SETTINGS,
        ACTION_SETTINGS,
    )
}
