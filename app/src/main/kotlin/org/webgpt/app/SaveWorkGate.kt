package org.webgpt.app

/**
 * How many download/save jobs may run at once, and how many may
 * wait behind them. Plain Kotlin, so the rule can be checked
 * without Android; every method locks, because jobs are submitted
 * on the UI thread and finish on their worker threads.
 *
 * Each job used to spawn its own thread with its own free-space
 * allowance, so a page (or a fast thumb on the menu) could start
 * any number at once: that many connections and file writes on a
 * Go-edition phone, each allowed to write down to the same
 * free-space reserve, so together they could take the phone's
 * last bytes anyway. Two run at a time now, the rest queue in
 * arrival order, and past the queue cap a job is refused instead
 * of stacking without limit — a waiting job can hold the bytes
 * it means to save.
 */
internal class SaveWorkGate(
    private val maxActive: Int = MAX_ACTIVE,
    private val maxWaiting: Int = MAX_WAITING,
) {

    enum class Submit { RUN, QUEUED, FULL }

    /** A waiting job: its thread name and the work itself. */
    class Job(val name: String, val work: () -> Unit)

    private val lock = Any()
    private var active = 0
    private val waiting = mutableListOf<Job>()

    val activeCount: Int get() = synchronized(lock) { active }
    val waitingCount: Int get() = synchronized(lock) { waiting.size }

    /**
     * Offers [job]. [Submit.RUN] means a slot was free and the
     * caller must start it now; [Submit.QUEUED] means it waits
     * and [finish] will hand it back when a slot frees;
     * [Submit.FULL] means it was not taken at all.
     */
    fun submit(job: Job): Submit = synchronized(lock) {
        when {
            active < maxActive && waiting.isEmpty() -> {
                active++
                Submit.RUN
            }
            waiting.size >= maxWaiting -> Submit.FULL
            else -> {
                waiting.add(job)
                Submit.QUEUED
            }
        }
    }

    /**
     * One running job ended. Returns the next waiting job, which
     * takes over the freed slot (the active count does not
     * change), or null when nothing waits and the slot closes.
     * Finishing more often than jobs ran never drives the count
     * below zero.
     */
    fun finish(): Job? = synchronized(lock) {
        if (waiting.isNotEmpty()) {
            waiting.removeAt(0)
        } else {
            if (active > 0) active--
            null
        }
    }

    /**
     * Drops every waiting job without running it (teardown).
     * Jobs already running keep their slots until they finish.
     */
    fun clear() = synchronized(lock) { waiting.clear() }

    companion object {
        const val MAX_ACTIVE = 2
        const val MAX_WAITING = 4
    }
}
