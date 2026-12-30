package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * draw-over-other-apps settings, kept pure
 * so it can be JVM-tested.
 *
 * A helper that floats over other apps
 * (a quick-note bubble, a screen reader
 * overlay) only works once it is allowed
 * to draw over them. Granting that meant
 * digging through the phone Settings app
 * on a keypad. The draw-over-apps screen
 * is the first choice; the top of the
 * phone settings is the fallback, where
 * it can still be reached. FlipGPT itself
 * never asks for this permission.
 */
object OverlaySettingsLink {

    /** Settings.ACTION_MANAGE_OVERLAY_PERMISSION. */
    const val ACTION_MANAGE_OVERLAY_PERMISSION =
        "android.settings.action.MANAGE_OVERLAY_PERMISSION"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_MANAGE_OVERLAY_PERMISSION,
        ACTION_SETTINGS,
    )
}
