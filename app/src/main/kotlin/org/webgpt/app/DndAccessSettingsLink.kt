package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * Do Not Disturb access screen, kept
 * pure so it can be JVM-tested.
 *
 * A helper that silences the phone on a
 * schedule (bedtime, a meeting) only
 * works once it is granted Do Not
 * Disturb access. Granting that meant
 * digging through the phone Settings app
 * on a keypad. The Do Not Disturb access
 * screen is the first choice; the top of
 * the phone settings is the fallback,
 * where it can still be reached. FlipGPT
 * itself never asks for this access.
 */
object DndAccessSettingsLink {

    /** Settings.ACTION_CONDITION_PROVIDER_SETTINGS. */
    const val ACTION_CONDITION_PROVIDER_SETTINGS =
        "android.settings.ACTION_CONDITION_PROVIDER_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_CONDITION_PROVIDER_SETTINGS,
        ACTION_SETTINGS,
    )
}
