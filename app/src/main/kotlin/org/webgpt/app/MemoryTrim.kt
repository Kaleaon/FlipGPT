package org.webgpt.app

/**
 * Whether a system memory-trim request should drop the WebView
 * resource cache held in RAM. Plain Kotlin, so the rule can be
 * checked without Android; the level values mirror
 * ComponentCallbacks2.TRIM_MEMORY_*.
 *
 * FlipGPT runs on low-memory Go phones, where the system asks
 * apps to give memory back before it starts killing them. The
 * resource cache in RAM is the one large thing FlipGPT can
 * release without losing the conversation: the page, its
 * history and any draft stay, and a dropped resource is simply
 * fetched again (the disk cache is kept, so that refetch is
 * usually local). A mild running warning is not worth that
 * refetch; low/critical while running, the UI going hidden,
 * and every background level are.
 */
internal object MemoryTrim {

    // ComponentCallbacks2 levels, copied so this stays pure.
    const val RUNNING_MODERATE = 5
    const val RUNNING_LOW = 10
    const val RUNNING_CRITICAL = 15
    const val UI_HIDDEN = 20
    const val BACKGROUND = 40
    const val MODERATE = 60
    const val COMPLETE = 80

    fun shouldClearRamCache(level: Int): Boolean = when (level) {
        RUNNING_LOW, RUNNING_CRITICAL, UI_HIDDEN,
        BACKGROUND, MODERATE, COMPLETE -> true
        // A level beyond COMPLETE from a newer Android is at
        // least as urgent; anything else (including
        // RUNNING_MODERATE and unknown low values) is not.
        else -> level > COMPLETE
    }
}
