package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * tap-to-pay screen, kept pure so it can
 * be JVM-tested.
 *
 * Paying by tapping the phone needs a
 * payment app chosen as the tap-to-pay
 * default, and that choice meant digging
 * through the phone Settings app on a
 * keypad. The tap-to-pay screen is the
 * first choice; the wider NFC settings
 * are next, and the top of the phone
 * settings is the last fallback for
 * phones that offer neither directly.
 */
object NfcPaymentSettingsLink {

    /** Settings.ACTION_NFC_PAYMENT_SETTINGS. */
    const val ACTION_NFC_PAYMENT_SETTINGS =
        "android.settings.NFC_PAYMENT_SETTINGS"

    /** Settings.ACTION_NFC_SETTINGS. */
    const val ACTION_NFC_SETTINGS =
        "android.settings.NFC_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_NFC_PAYMENT_SETTINGS,
        ACTION_NFC_SETTINGS,
        ACTION_SETTINGS,
    )
}
