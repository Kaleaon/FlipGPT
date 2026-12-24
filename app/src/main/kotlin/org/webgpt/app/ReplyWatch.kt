package org.webgpt.app

/**
 * Pure decisions for "buzz when the reply finishes": KeypadLayer polls
 * the page's stop-button state while FlipGPT is in front and feeds each
 * answer here. A buzz is owed only for a real generating period that
 * then ends — not for a stop-button flicker on page load, not for an
 * answer so fast it was already there, and not when the user stopped
 * the reply themselves from the menu (they know; they just did it).
 *
 * The page path is deliberately not tracked: sending the first message
 * of a new chat navigates / to /c/<id> mid-stream, and that reply is
 * exactly the one worth buzzing for.
 */
internal object ReplyWatch {

    /** A generating period shorter than this never buzzes. */
    const val MIN_GENERATING_MS = 4_000L

    /** Idle polls in a row before a finish counts (one can be a blip). */
    const val IDLE_CONFIRM_POLLS = 2

    /** How long a user-pressed stop suppresses the finish buzz. */
    const val SUPPRESS_MS = 15_000L

    data class State(
        val generatingSinceMs: Long = -1L,
        val idlePolls: Int = 0,
        val suppressUntilMs: Long = -1L,
    )

    data class Result(val state: State, val buzz: Boolean)

    /** The user stopped this reply themselves; do not buzz for it. */
    fun suppressNext(state: State, nowMs: Long): State =
        state.copy(suppressUntilMs = nowMs + SUPPRESS_MS)

    fun observe(state: State, generating: Boolean, nowMs: Long): Result {
        if (generating) {
            val since = if (state.generatingSinceMs >= 0L) {
                state.generatingSinceMs
            } else {
                nowMs
            }
            return Result(
                state.copy(generatingSinceMs = since, idlePolls = 0),
                buzz = false,
            )
        }
        if (state.generatingSinceMs < 0L) {
            return Result(state.copy(idlePolls = 0), buzz = false)
        }
        val idlePolls = state.idlePolls + 1
        if (idlePolls < IDLE_CONFIRM_POLLS) {
            return Result(state.copy(idlePolls = idlePolls), buzz = false)
        }
        val buzz = nowMs - state.generatingSinceMs >= MIN_GENERATING_MS &&
            nowMs > state.suppressUntilMs
        return Result(
            State(suppressUntilMs = state.suppressUntilMs),
            buzz = buzz,
        )
    }
}
