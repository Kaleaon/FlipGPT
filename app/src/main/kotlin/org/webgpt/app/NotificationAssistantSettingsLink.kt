package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone notification
 * assistant settings, kept pure so it can be
 * JVM-tested.
 *
 * On newer phones an assistant app can read, adjust
 * or dismiss other apps' notifications and turn Do
 * Not Disturb on or off, yet choosing that assistant
 * (or none) meant digging through the phone Settings
 * app on a keypad. The notification assistant screen
 * is the first choice, then the top of the phone
 * settings, where the choice can still be reached on
 * phones that do not offer the assistant screen.
 * FlipGPT itself never asks to be that assistant.
 */
object NotificationAssistantSettingsLink {

    /** Settings.ACTION_NOTIFICATION_ASSISTANT_SETTINGS. */
    const val ACTION_NOTIFICATION_ASSISTANT_SETTINGS =
        "android.settings.NOTIFICATION_ASSISTANT_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_NOTIFICATION_ASSISTANT_SETTINGS,
        ACTION_SETTINGS,
    )
}
