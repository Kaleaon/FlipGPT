package org.webgpt.app

/**
 * Audio focus for Read aloud (pure, JVM-tested).
 *
 * Nothing asked the phone for the sound before speaking, so a
 * reading talked over music, and — worse — kept talking over an
 * incoming call or another app that took the sound, with the
 * place in the answer lost under the interruption. Now a
 * reading asks for transient focus when it starts (music pauses
 * and comes back after), pauses itself when the sound is taken
 * for a while (a call, a notification voice) and picks up again
 * when the sound returns, and stays paused for a manual Resume
 * when another app takes the sound for good, instead of
 * fighting it. Starting a reading while the phone is busy (the
 * focus request fails, as during a call) holds it paused at the
 * start rather than speaking over the call; a delayed grant
 * resumes by itself when the sound frees up.
 */
internal object ReadingFocus {

    enum class ChangeAction {
        NONE, PAUSE_FOR_NOW, PAUSE_UNTIL_RESUMED, RESUME,
    }

    enum class StartAction { SPEAK, HOLD_PAUSED }

    // AudioManager values, copied so this stays pure and testable.
    const val AUDIOFOCUS_GAIN = 1
    const val AUDIOFOCUS_LOSS = -1
    const val AUDIOFOCUS_LOSS_TRANSIENT = -2
    const val AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK = -3
    const val REQUEST_FAILED = 0
    const val REQUEST_GRANTED = 1
    const val REQUEST_DELAYED = 2

    /**
     * What a focus [change] does to a reading. [speaking] is a
     * reading under way; [pausedByFocus] is one this focus loss
     * paused earlier, the only kind a later gain may resume —
     * a reading the user paused stays paused.
     */
    fun changeAction(
        change: Int,
        speaking: Boolean,
        pausedByFocus: Boolean,
    ): ChangeAction = when (change) {
        // Ducking is for music under a voice; a voice under a
        // voice is just two people talking, so pause instead.
        AUDIOFOCUS_LOSS_TRANSIENT,
        AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
            if (speaking) ChangeAction.PAUSE_FOR_NOW
            else ChangeAction.NONE
        AUDIOFOCUS_LOSS ->
            if (speaking) ChangeAction.PAUSE_UNTIL_RESUMED
            else ChangeAction.NONE
        AUDIOFOCUS_GAIN ->
            if (pausedByFocus && !speaking) ChangeAction.RESUME
            else ChangeAction.NONE
        else -> ChangeAction.NONE
    }

    /**
     * Whether a reading may start after asking for the sound.
     * An unknown result never blocks a reading the user asked
     * for; only a refused or delayed grant holds it.
     */
    fun startAction(requestResult: Int): StartAction = when (requestResult) {
        REQUEST_FAILED, REQUEST_DELAYED -> StartAction.HOLD_PAUSED
        else -> StartAction.SPEAK
    }
}
