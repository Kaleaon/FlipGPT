package org.webgpt.app

/**
 * Volume-key scrolling for keypad phones. The side volume rocker
 * is the easiest key to reach while reading a long reply, and
 * reader apps on flips use it as page up/down — but it is also
 * the only volume control, so this is opt-in (Settings, off by
 * default) and it hands the keys back to volume while Read
 * aloud is speaking, when turning the voice up or down is what
 * the press means. Pure logic, JVM-tested.
 */
internal object VolumeScroll {

    /** Volume Up reads back toward the top, Volume Down onward. */
    fun direction(volumeUp: Boolean): Int = if (volumeUp) -1 else 1

    fun shouldScroll(enabled: Boolean, readingAloud: Boolean): Boolean =
        enabled && !readingAloud
}
