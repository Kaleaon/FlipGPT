package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * modify-system-settings screen, kept
 * pure so it can be JVM-tested.
 *
 * A helper that changes phone-wide
 * settings for you (brightness on a
 * schedule, a ringtone switch) only
 * works once it is allowed to modify
 * system settings. Granting that meant
 * digging through the phone Settings app
 * on a keypad. The modify-system-settings
 * screen is the first choice; the top of
 * the phone settings is the fallback,
 * where it can still be reached. FlipGPT
 * itself never asks for this permission.
 */
object WriteSettingsLink {

    /** Settings.ACTION_MANAGE_WRITE_SETTINGS. */
    const val ACTION_MANAGE_WRITE_SETTINGS =
        "android.settings.action.MANAGE_WRITE_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_MANAGE_WRITE_SETTINGS,
        ACTION_SETTINGS,
    )
}
