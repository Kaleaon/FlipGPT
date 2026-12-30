package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * notification access settings, kept pure
 * so it can be JVM-tested.
 *
 * FlipGPT buzzes when a reply finishes,
 * but some phones pair that with a
 * notification-reading helper (a watch,
 * a second phone, an accessibility tool)
 * that only works once it is granted
 * notification access. Granting it meant
 * digging through the phone Settings app
 * on a keypad. The notification access
 * screen is the first choice; the top of
 * the phone settings is the fallback,
 * where it can still be reached. FlipGPT
 * itself never asks for this access.
 */
object NotificationListenerSettingsLink {

    /** Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS. */
    const val ACTION_NOTIFICATION_LISTENER_SETTINGS =
        "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_NOTIFICATION_LISTENER_SETTINGS,
        ACTION_SETTINGS,
    )
}
