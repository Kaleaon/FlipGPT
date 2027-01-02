package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone Do Not
 * Disturb priority settings, kept pure so it can
 * be JVM-tested.
 *
 * Priority mode decides which calls, messages and
 * alarms may break through Do Not Disturb, yet
 * that screen meant digging through the phone
 * Settings app on a keypad. The priority screen
 * is the first choice, then the wider Do Not
 * Disturb screen, then the top of the phone
 * settings, where the choice can still be
 * reached on phones that do not offer the
 * priority screen directly.
 */
object ZenModePrioritySettingsLink {

    /** Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS. */
    const val ACTION_ZEN_MODE_PRIORITY_SETTINGS =
        "android.settings.ZEN_MODE_PRIORITY_SETTINGS"

    /** Settings.ACTION_ZEN_MODE_SETTINGS. */
    const val ACTION_ZEN_MODE_SETTINGS =
        "android.settings.ZEN_MODE_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_ZEN_MODE_PRIORITY_SETTINGS,
        ACTION_ZEN_MODE_SETTINGS,
        ACTION_SETTINGS,
    )
}
