package org.webgpt.app

/**
 * Camera/microphone requests waiting on the runtime-permission
 * prompt. Plain Kotlin, so the rule can be checked without Android.
 *
 * Main page and popups share one handler, and one slot loses work:
 * a second request arriving while the prompt is up (voice in a
 * popup, camera on the page) used to deny the first outright and
 * take its place, so the first feature failed even though the user
 * was about to approve it. Requests queue instead, in arrival
 * order; only the active one has a prompt up, and each later one
 * is re-checked when its turn comes, because it may need a
 * different permission than the prompt before it asked for. The
 * queue is capped so a page cannot stack requests without limit
 * behind a prompt the user has not answered. A request the page
 * cancels while it waits leaves the queue at once, so dead
 * requests cannot fill the cap or be granted after the fact.
 */
internal class PermissionQueue<T>(private val maxWaiting: Int = MAX_WAITING) {

    enum class Add { PROMPT, QUEUED, FULL }

    enum class Cancel { ACTIVE, WAITING, ABSENT }

    private var active: T? = null
    private val waiting = mutableListOf<T>()

    /** Active plus waiting; the cap counts both. */
    val size: Int get() = (if (active != null) 1 else 0) + waiting.size

    /** The request whose prompt is up (or whose turn just came). */
    val activeItem: T? get() = active

    /**
     * Queues [item]. [Add.PROMPT] means it became active and the
     * caller must ask; [Add.QUEUED] means a prompt is already up
     * for the ones ahead of it; [Add.FULL] means it was not queued
     * and the ones already waiting are untouched.
     */
    fun add(item: T): Add = when {
        size >= maxWaiting -> Add.FULL
        active == null -> {
            active = item
            Add.PROMPT
        }
        else -> {
            waiting.add(item)
            Add.QUEUED
        }
    }

    /**
     * The active request is answered; the next waiting one, if any,
     * becomes active. Returns the finished request, or null when
     * nothing was active.
     */
    fun finishActive(): T? {
        val done = active ?: return null
        active = if (waiting.isEmpty()) null else waiting.removeAt(0)
        return done
    }

    /**
     * Drops [item] wherever it waits (its handling failed). True
     * when it was the active one, so the caller knows the next
     * waiting request now needs its turn started.
     */
    fun remove(item: T): Boolean {
        if (active == item) {
            finishActive()
            return true
        }
        waiting.remove(item)
        return false
    }

    /**
     * The page withdrew [item] (it navigated away or gave up
     * waiting), so it is owed no answer and must not hold a queue
     * slot against later requests. [Cancel.ACTIVE] means its
     * system prompt is still on screen: the next request is
     * promoted here, but its turn must not start until that
     * prompt's result arrives and is discarded. [Cancel.WAITING]
     * simply frees the slot. [Cancel.ABSENT] — already answered,
     * refused for a full queue, or cancelled twice — changes
     * nothing.
     */
    fun cancel(item: T): Cancel = when {
        active == item -> {
            finishActive()
            Cancel.ACTIVE
        }
        waiting.remove(item) -> Cancel.WAITING
        else -> Cancel.ABSENT
    }

    /** Every request still owed an answer, active first (teardown). */
    fun clear(): List<T> {
        val owed = listOfNotNull(active) + waiting
        active = null
        waiting.clear()
        return owed
    }

    companion object {
        const val MAX_WAITING = 4
    }
}
