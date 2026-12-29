package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * autofill settings, kept pure so it can be
 * JVM-tested.
 *
 * Signing in means typing an email and
 * password on a keypad, so the phone
 * autofill service remembering them is the
 * difference between one sign-in and many.
 * If no autofill service is chosen, or the
 * wrong one is, that is fixed on the phone
 * autofill screen. Reaching it meant digging
 * through the phone Settings app on a
 * keypad. The autofill screen is the first
 * choice; the top of the phone settings is
 * the fallback for phones that do not offer
 * it directly.
 */
object AutofillSettingsLink {

    /** Settings.ACTION_AUTOFILL_SETTINGS. */
    const val ACTION_AUTOFILL_SETTINGS =
        "android.settings.AUTOFILL_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_AUTOFILL_SETTINGS,
        ACTION_SETTINGS,
    )
}
