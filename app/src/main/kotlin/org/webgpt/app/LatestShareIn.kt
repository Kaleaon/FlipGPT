package org.webgpt.app

/**
 * Which shared file is the one being attached. Plain Kotlin, so
 * the rule can be checked without Android; every method locks,
 * because shares arrive on the UI thread while their copies run
 * on worker threads.
 *
 * Each share used to spawn its own copy thread, and every copy
 * landed in the same pending slot whenever it happened to finish.
 * Two shares in quick succession therefore raced: a slow first
 * file could finish after the second and silently replace it, so
 * the file that attached was not the one last shared — and until
 * one of them finished, both copies (each allowed down to the
 * same free-space reserve, each holding its base64 text) ran at
 * once on a Go-edition phone. The newest share wins now: starting
 * one supersedes every earlier copy, which stops at its next
 * chunk instead of landing.
 */
internal class LatestShareIn {

    private val lock = Any()
    private var generation = 0L

    /** Starts a share; returns its token. Earlier tokens go stale. */
    fun begin(): Long = synchronized(lock) { ++generation }

    /** Whether [token] is still the newest share. */
    fun isCurrent(token: Long): Boolean = synchronized(lock) { token == generation }

    /**
     * Supersedes whatever is in flight without starting a share
     * (teardown), so a copy finishing afterwards lands nowhere.
     */
    fun invalidate() {
        synchronized(lock) { generation++ }
    }
}
