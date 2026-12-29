package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone accessibility
 * settings, kept pure so it can be JVM-tested.
 *
 * FlipGPT can enlarge the page text and read replies
 * aloud, but the phone-wide switches behind those — large
 * text, magnification, the speech voice — live in the
 * phone Settings app, and reaching them meant digging
 * through it on a keypad. The accessibility screen is the
 * first choice; phones that do not offer it fall back to
 * the top of the phone settings, where accessibility can
 * still be reached.
 */
object AccessibilitySettingsLink {

    /** Settings.ACTION_ACCESSIBILITY_SETTINGS. */
    const val ACTION_ACCESSIBILITY_SETTINGS =
        "android.settings.ACCESSIBILITY_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_ACCESSIBILITY_SETTINGS,
        ACTION_SETTINGS,
    )
}
