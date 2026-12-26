package org.webgpt.app

/**
 * Screen brightness for keypad phones. The phone's brightness slider
 * is a touch control, so on the Schok there is no way to dim the
 * screen for night reading or push it up in bright light without
 * leaving the chat for Settings. This menu step cycles a
 * window-only override: it holds while FlipGPT is in front and
 * never touches the phone's own brightness setting. Pure logic,
 * JVM-tested.
 */
internal object ScreenBrightness {
    /** 0 means "follow the phone setting"; the rest are percents. */
    val LEVELS = intArrayOf(0, 25, 40, 55, 70, 85, 100)
    const val DEFAULT = 0

    /** Nearest known level; unknown/corrupt prefs follow the phone. */
    fun sanitize(value: Int): Int =
        if (value in LEVELS) value else DEFAULT

    /** Next step up, wrapping from full back to the phone setting. */
    fun next(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index + 1) % LEVELS.size]
    }

    /**
     * Value for WindowManager.LayoutParams.screenBrightness:
     * -1 (BRIGHTNESS_OVERRIDE_NONE) hands the screen back to the
     * phone setting; a percent becomes its 0.0-1.0 fraction.
     */
    fun windowValue(level: Int): Float {
        val safe = sanitize(level)
        return if (safe == 0) -1.0f else safe / 100.0f
    }
}
