package org.webgpt.app

/**
 * Headset / media keys for Read aloud (pure, JVM-tested).
 *
 * Pause, resume, skip and stop all lived in the left-softkey
 * menu, so pausing a long reading when someone walks in meant
 * opening the menu and stepping to the entry — with the voice
 * still talking over the interruption. A headset button or a
 * keyboard's media keys are the controls a listener already
 * has in hand, and nothing in the app answered them.
 *
 * The keys are only FlipGPT's while a reading exists (speaking,
 * paused, or asked for before the voice was ready). With no
 * reading they are not consumed at all, so they keep whatever
 * meaning the phone gives them. Play and Pause are one-way:
 * Play while already speaking (or Pause while already paused)
 * is consumed but changes nothing, never toggling by accident.
 * The headset hook and Play/Pause toggle, Stop ends the
 * reading, and Next/Previous move one part, like Skip in
 * reading. A reading still waiting for the voice has no parts
 * to skip between yet, so Next/Previous are consumed quietly
 * there rather than falling through to another app mid-reading.
 */
internal object MediaKeys {

    enum class State { IDLE, SPEAKING, PAUSED, PENDING }

    enum class Action {
        NONE, PAUSE, RESUME, TOGGLE, STOP, SKIP_FORWARD, SKIP_BACK,
    }

    // KeyEvent codes, copied so this stays pure and testable.
    const val KEYCODE_HEADSETHOOK = 79
    const val KEYCODE_MEDIA_PLAY_PAUSE = 85
    const val KEYCODE_MEDIA_STOP = 86
    const val KEYCODE_MEDIA_NEXT = 87
    const val KEYCODE_MEDIA_PREVIOUS = 88
    const val KEYCODE_MEDIA_PLAY = 126
    const val KEYCODE_MEDIA_PAUSE = 127

    private val MEDIA_KEYS = setOf(
        KEYCODE_HEADSETHOOK, KEYCODE_MEDIA_PLAY_PAUSE,
        KEYCODE_MEDIA_STOP, KEYCODE_MEDIA_NEXT,
        KEYCODE_MEDIA_PREVIOUS, KEYCODE_MEDIA_PLAY,
        KEYCODE_MEDIA_PAUSE,
    )

    fun isMediaKey(keyCode: Int): Boolean = keyCode in MEDIA_KEYS

    /**
     * What [keyCode] does to a reading in [state], or null when
     * the key is not FlipGPT's to consume (not a media key, or
     * no reading exists). [Action.NONE] means consume the key
     * but change nothing.
     */
    fun action(keyCode: Int, state: State): Action? {
        if (!isMediaKey(keyCode) || state == State.IDLE) return null
        return when (keyCode) {
            KEYCODE_MEDIA_PLAY ->
                if (state == State.PAUSED) Action.RESUME else Action.NONE
            KEYCODE_MEDIA_PAUSE ->
                if (state == State.PAUSED) Action.NONE else Action.PAUSE
            KEYCODE_HEADSETHOOK, KEYCODE_MEDIA_PLAY_PAUSE ->
                Action.TOGGLE
            KEYCODE_MEDIA_STOP -> Action.STOP
            KEYCODE_MEDIA_NEXT ->
                if (state == State.PENDING) Action.NONE
                else Action.SKIP_FORWARD
            KEYCODE_MEDIA_PREVIOUS ->
                if (state == State.PENDING) Action.NONE
                else Action.SKIP_BACK
            else -> null
        }
    }
}
