package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone all-files
 * access settings, kept pure so it can be JVM-tested.
 *
 * On newer phones a saved chat or download can sit
 * outside the folders FlipGPT reaches by default,
 * yet granting wider file access meant digging
 * through the phone Settings app on a keypad. The
 * per-app screen is the first choice (it needs this
 * app package name in the intent data, added by the
 * caller), then the phone-wide all-files list, then
 * the top of the phone settings, where storage can
 * still be reached on phones that do not offer the
 * all-files screens. FlipGPT never asks for this
 * access itself; the choice stays with the user.
 */
object AllFilesAccessSettingsLink {

    /** Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION. */
    const val ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION =
        "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION"

    /** Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION. */
    const val ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION =
        "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION,
        ACTION_SETTINGS,
    )

    /** Only the per-app screen takes a package data URI. */
    fun needsPackageData(action: String): Boolean =
        action == ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
}
