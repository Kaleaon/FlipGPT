package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins the waiting-on-a-prompt queue: the first action asks, later
 * ones queue behind it instead of replacing it, the queue is capped,
 * and draining or clearing leaves nothing behind.
 */
class PendingActionsTest {

    @Test
    fun firstAsksLaterOnesQueueInOrder() {
        val pending = PendingActions()
        val ran = mutableListOf<Int>()
        assertEquals(PendingActions.Add.PROMPT, pending.add { ran.add(1) })
        assertEquals(PendingActions.Add.QUEUED, pending.add { ran.add(2) })
        assertEquals(PendingActions.Add.QUEUED, pending.add { ran.add(3) })
        pending.drain().forEach { it() }
        assertEquals(listOf(1, 2, 3), ran)
        assertEquals(0, pending.size)
    }

    @Test
    fun queueIsCappedAndRefusalKeepsTheWaitingOnes() {
        val pending = PendingActions(maxWaiting = 2)
        assertEquals(PendingActions.Add.PROMPT, pending.add {})
        assertEquals(PendingActions.Add.QUEUED, pending.add {})
        assertEquals(PendingActions.Add.FULL, pending.add {})
        assertEquals(2, pending.size)
    }

    @Test
    fun drainEmptiesSoTheNextActionAsksAgain() {
        val pending = PendingActions()
        pending.add {}
        assertEquals(1, pending.drain().size)
        assertEquals(PendingActions.Add.PROMPT, pending.add {})
    }

    @Test
    fun clearDropsWithoutRunning() {
        val pending = PendingActions()
        var ran = false
        pending.add { ran = true }
        pending.clear()
        assertEquals(0, pending.size)
        assertEquals(false, ran)
        assertEquals(PendingActions.Add.PROMPT, pending.add {})
    }
}
