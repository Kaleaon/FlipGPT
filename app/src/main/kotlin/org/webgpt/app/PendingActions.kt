package org.webgpt.app

/**
 * Actions waiting on one permission prompt. Plain Kotlin, so the rule
 * can be checked without Android.
 *
 * A single slot loses work: a second save started while the storage
 * prompt is up would replace the first, which then never runs and
 * never says so. Waiting actions queue instead, in the order they
 * arrived, and the prompt is asked once for the whole queue. The
 * queue is capped because a waiting action can hold the bytes it
 * means to save, and a page must not stack those without limit
 * behind a prompt the user has not answered.
 */
internal class PendingActions(private val maxWaiting: Int = MAX_WAITING) {

    enum class Add { PROMPT, QUEUED, FULL }

    private val waiting = mutableListOf<() -> Unit>()

    val size: Int get() = waiting.size

    /**
     * Queues [action]. [Add.PROMPT] means it is the first waiting and
     * the caller must ask; [Add.QUEUED] means a prompt is already up
     * for the ones ahead of it; [Add.FULL] means it was not queued.
     */
    fun add(action: () -> Unit): Add = when {
        waiting.size >= maxWaiting -> Add.FULL
        waiting.isEmpty() -> {
            waiting.add(action)
            Add.PROMPT
        }
        else -> {
            waiting.add(action)
            Add.QUEUED
        }
    }

    /** Every waiting action in arrival order; the queue is empty after. */
    fun drain(): List<() -> Unit> {
        val actions = waiting.toList()
        waiting.clear()
        return actions
    }

    /** Drops every waiting action without running it (teardown). */
    fun clear() {
        waiting.clear()
    }

    companion object {
        const val MAX_WAITING = 4
    }
}
