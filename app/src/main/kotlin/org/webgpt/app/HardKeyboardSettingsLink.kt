package org.webgpt.app

/**
 * How FlipGPT Settings opens the phone
 * physical-keyboard screen, kept pure so
 * it can be JVM-tested.
 *
 * This phone is driven by its keypad, so
 * the physical-keyboard options (layout,
 * repeat behaviour where the phone offers
 * them) matter more here than on a touch
 * phone, yet reaching that screen meant
 * digging through the phone Settings app
 * on a keypad. The physical-keyboard
 * screen is the first choice; the wider
 * on-screen keyboard settings are next,
 * and the top of the phone settings is
 * the last fallback for phones that offer
 * neither directly.
 */
object HardKeyboardSettingsLink {

    /** Settings.ACTION_HARD_KEYBOARD_SETTINGS. */
    const val ACTION_HARD_KEYBOARD_SETTINGS =
        "android.settings.HARD_KEYBOARD_SETTINGS"

    /** Settings.ACTION_INPUT_METHOD_SETTINGS. */
    const val ACTION_INPUT_METHOD_SETTINGS =
        "android.settings.INPUT_METHOD_SETTINGS"

    /** Settings.ACTION_SETTINGS. */
    const val ACTION_SETTINGS =
        "android.settings.SETTINGS"

    /** Actions to try, in order. */
    fun actions(): List<String> = listOf(
        ACTION_HARD_KEYBOARD_SETTINGS,
        ACTION_INPUT_METHOD_SETTINGS,
        ACTION_SETTINGS,
    )
}
