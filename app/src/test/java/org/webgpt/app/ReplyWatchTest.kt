package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyWatchTest {

    private fun run(
        vararg polls: Pair<Boolean, Long>,
    ): List<Boolean> {
        var state = ReplyWatch.State()
        return polls.map { (generating, nowMs) ->
            val result = ReplyWatch.observe(state, generating, nowMs)
            state = result.state
            result.buzz
        }
    }

    @Test
    fun longReplyBuzzesOnceWhenItFinishes() {
        val buzzes = run(
            true to 0L,
            true to 2_500L,
            true to 5_000L,
            false to 7_500L,
            false to 10_000L,
            false to 12_500L,
        )
        assertTrue(buzzes[4])
        assertTrue(buzzes.count { it } == 1)
    }

    @Test
    fun instantAnswerNeverBuzzes() {
        val buzzes = run(
            true to 0L,
            false to 1_000L,
            false to 2_000L,
        )
        assertFalse(buzzes.any { it })
    }

    @Test
    fun oneIdleBlipMidStreamDoesNotBuzzOrReset() {
        val buzzes = run(
            true to 0L,
            true to 2_500L,
            false to 5_000L,
            true to 7_500L,
            false to 10_000L,
            false to 12_500L,
        )
        assertFalse(buzzes[2])
        assertTrue(buzzes[5])
        assertTrue(buzzes.count { it } == 1)
    }

    @Test
    fun idlePageNeverBuzzes() {
        val buzzes = run(false to 0L, false to 2_500L, false to 5_000L)
        assertFalse(buzzes.any { it })
    }

    @Test
    fun userStoppedReplyDoesNotBuzz() {
        var state = ReplyWatch.State()
        state = ReplyWatch.observe(state, true, 0L).state
        state = ReplyWatch.observe(state, true, 5_000L).state
        state = ReplyWatch.suppressNext(state, 6_000L)
        val first = ReplyWatch.observe(state, false, 7_500L)
        val second = ReplyWatch.observe(first.state, false, 10_000L)
        assertFalse(first.buzz)
        assertFalse(second.buzz)
    }

    @Test
    fun nextReplyAfterAStoppedOneBuzzesAgain() {
        var state = ReplyWatch.State()
        state = ReplyWatch.observe(state, true, 0L).state
        state = ReplyWatch.suppressNext(state, 1_000L)
        state = ReplyWatch.observe(state, false, 2_500L).state
        state = ReplyWatch.observe(state, false, 5_000L).state
        // A fresh reply long after the stop: suppression has expired.
        state = ReplyWatch.observe(state, true, 60_000L).state
        state = ReplyWatch.observe(state, true, 65_000L).state
        val first = ReplyWatch.observe(state, false, 67_500L)
        val second = ReplyWatch.observe(first.state, false, 70_000L)
        assertTrue(second.buzz)
    }
}
