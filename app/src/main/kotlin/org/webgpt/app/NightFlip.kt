package org.webgpt.app

/**
 * Whether the system night mode actually flipped. Plain Kotlin,
 * so the rule can be checked without Android; the uiMode values
 * mirror Configuration.UI_MODE_NIGHT_*.
 *
 * MainActivity declares every configChanges flag, so a dark-mode
 * switch does not recreate it — the WebView and its conversation
 * survive, which is the point. The cost is that anything colored
 * once at creation keeps the old mode's colors until something
 * re-applies them: each WebView's pre-paint background, the
 * loading overlay behind its logo, the progress bar. Those only
 * need redoing when night mode itself flips, not on every
 * keyboard, orientation or font-scale change that also arrives
 * through onConfigurationChanged. The first observation counts
 * as a flip, so a view colored before tracking started is
 * brought in line instead of trusted.
 */
internal class NightFlip {

    private var lastNight: Boolean? = null

    /** Records [isNight]; true when it differs from last time. */
    fun observe(isNight: Boolean): Boolean {
        val flipped = lastNight != isNight
        lastNight = isNight
        return flipped
    }

    companion object {
        // Configuration.UI_MODE_NIGHT_* values, copied to stay pure.
        const val NIGHT_MASK = 0x30
        const val NIGHT_NO = 0x10
        const val NIGHT_YES = 0x20

        /**
         * Night only when the mask says yes outright; undefined
         * and no both read as light, matching Context.isDarkMode.
         */
        fun isNight(uiMode: Int): Boolean =
            uiMode and NIGHT_MASK == NIGHT_YES
    }
}
