package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone app-language
 * settings, kept pure so it can be JVM-tested.
 *
 * On newer phones FlipGPT can run in a different
 * language from the rest of the phone, yet that
 * per-app screen meant digging through the phone
 * Settings app on a keypad. The app-language screen
 * is the first choice (it needs this app's package
 * name in the intent data, added by the caller),
 * then the phone-wide language settings, then the
 * top of the phone settings, where language can
 * still be reached on phones that do not offer the
 * per-app screen.
 */
object AppLanguageSettingsLink {

    /** Settings.ACTION_APP_LOCALE_SETTINGS. */
    const val ACTION_APP_LOCALE_SETTINGS =
        "android.settings.APP_LOCALE_SETTINGS"

    /** Settings.ACTION_LOCALE_SETTINGS. */
    const val ACTION_LOCALE_SETTINGS =
        "android.settings.LOCALE_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_APP_LOCALE_SETTINGS,
        ACTION_LOCALE_SETTINGS,
        ACTION_SETTINGS,
    )

    /** Only the per-app screen takes a package data URI. */
    fun needsPackageData(action: String): Boolean =
        action == ACTION_APP_LOCALE_SETTINGS
}
