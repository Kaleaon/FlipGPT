package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone APN
 * settings, kept pure so it can be
 * JVM-tested.
 *
 * Away from Wi-Fi, ChatGPT rides on mobile
 * data, and a wrong or missing APN leaves
 * that data dead while calls and signal
 * look fine. Fixing it meant digging
 * through the phone Settings app on a
 * keypad. The APN screen is the first
 * choice; the mobile network screen (where
 * APNs live on many phones) is next, and
 * the top of the phone settings is the
 * last fallback for phones that offer
 * neither directly.
 */
object ApnSettingsLink {

    /** Settings.ACTION_APN_SETTINGS. */
    const val ACTION_APN_SETTINGS =
        "android.settings.APN_SETTINGS"

    /** Settings.ACTION_DATA_ROAMING_SETTINGS. */
    const val ACTION_DATA_ROAMING_SETTINGS =
        "android.settings.DATA_ROAMING_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_APN_SETTINGS,
        ACTION_DATA_ROAMING_SETTINGS,
        ACTION_SETTINGS,
    )
}
