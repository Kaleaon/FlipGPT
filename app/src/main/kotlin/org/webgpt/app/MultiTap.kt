package org.webgpt.app

/**
 * The multi-tap keypad typing state machine (2 = abc, 3 = def, ...),
 * shared by the page bridge and native text boxes such as Find in
 * page. Pure logic, no Android types: callers pass the key code and
 * the cycle table and apply the returned [Action] to their own text
 * surface (JS insert in the page, EditText edit in a dialog), so the
 * two surfaces can never drift into different typing behaviour.
 *
 * The pending character is already on the surface; pressing the same
 * key again inside the caller's commit window replaces it with the
 * next character in its cycle. Committing only ends that window (and
 * drops Abc back to abc after its one capital).
 */
internal object MultiTap {

    const val MODE_ABC = 0
    const val MODE_ABC_NEXT = 1
    const val MODE_ABC_UPPER = 2
    const val MODE_123 = 3

    /** One surface's typing state; the page and a dialog each own one. */
    class State(var mode: Int = MODE_ABC) {
        var pendingKey: Int = -1
        var pendingIndex: Int = 0
    }

    sealed interface Action {
        data class Insert(val text: String) : Action
        data class ReplaceLast(val text: String) : Action
        data object DeleteBackward : Action
        data object None : Action
    }

    /**
     * One key press. [deleteCode] and [starCode] are the caller's Delete and * key codes;
     * [cycles] maps key codes to their character cycles, digit last.
     * The # mode key is the caller's: it calls [cycleMode] instead.
     */
    fun press(
        state: State,
        code: Int,
        deleteCode: Int,
        starCode: Int,
        cycles: Map<Int, String>,
    ): Action {
        if (code == deleteCode) {
            state.pendingKey = -1
            state.pendingIndex = 0
            return Action.DeleteBackward
        }
        val cycle = cycles[code] ?: return Action.None
        if (state.mode == MODE_123 && code != starCode) {
            commit(state)
            return Action.Insert(cycle.last().toString())
        }
        return if (code == state.pendingKey) {
            state.pendingIndex = (state.pendingIndex + 1) % cycle.length
            Action.ReplaceLast(applyCase(state, cycle[state.pendingIndex]))
        } else {
            commit(state)
            state.pendingKey = code
            state.pendingIndex = 0
            Action.Insert(applyCase(state, cycle[0]))
        }
    }

    /** Ends the cycle window; Abc drops back to abc after one capital. */
    fun commit(state: State) {
        if (state.pendingKey != -1 && state.mode == MODE_ABC_NEXT) {
            state.mode = MODE_ABC
        }
        state.pendingKey = -1
        state.pendingIndex = 0
    }

    /** The # key: abc -> Abc -> ABC -> 123 -> abc. Returns the new mode. */
    fun cycleMode(state: State): Int {
        commit(state)
        state.mode = (state.mode + 1) % 4
        return state.mode
    }

    private fun applyCase(state: State, ch: Char): String = when (state.mode) {
        MODE_ABC_UPPER, MODE_ABC_NEXT -> ch.uppercaseChar().toString()
        else -> ch.toString()
    }
}
