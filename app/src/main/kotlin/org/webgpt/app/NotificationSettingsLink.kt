package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone notification
 * settings for FlipGPT itself, kept pure so it can be
 * JVM-tested.
 *
 * Whether FlipGPT may alert at all — and whether an alert
 * buzzes, sounds or stays silent — is a phone-wide switch
 * behind any notice the app posts, yet changing it meant
 * digging through the phone Settings app on a keypad. The
 * per-app notification screen is the first choice; it
 * needs the app package named in an intent extra, or
 * Android shows the wrong app. The top of the phone
 * settings is the fallback, where notifications can still
 * be reached.
 */
object NotificationSettingsLink {

    /** Settings.ACTION_APP_NOTIFICATION_SETTINGS. */
    const val ACTION_APP_NOTIFICATION_SETTINGS =
        "android.settings.APP_NOTIFICATION_SETTINGS"

    /** Settings.EXTRA_APP_PACKAGE. */
    const val EXTRA_APP_PACKAGE =
        "android.provider.extra.APP_PACKAGE"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_APP_NOTIFICATION_SETTINGS,
        ACTION_SETTINGS,
    )

    /** True when [action] must carry the app package extra. */
    fun needsPackage(action: String): Boolean =
        action == ACTION_APP_NOTIFICATION_SETTINGS
}
