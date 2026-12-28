package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pins the download/save gate: only so many jobs run at once,
 * later ones queue in arrival order instead of each spawning
 * its own thread, the queue is capped, and a finishing job
 * hands its slot to the next waiting one.
 */
class SaveWorkGateTest {

    private fun job(name: String) = SaveWorkGate.Job(name) {}

    @Test
    fun firstJobsRunLaterOnesQueueInOrder() {
        val gate = SaveWorkGate(maxActive = 2, maxWaiting = 4)
        assertEquals(SaveWorkGate.Submit.RUN, gate.submit(job("a")))
        assertEquals(SaveWorkGate.Submit.RUN, gate.submit(job("b")))
        assertEquals(SaveWorkGate.Submit.QUEUED, gate.submit(job("c")))
        assertEquals(SaveWorkGate.Submit.QUEUED, gate.submit(job("d")))
        assertEquals(2, gate.activeCount)
        assertEquals(2, gate.waitingCount)
        assertEquals("c", gate.finish()?.name)
        assertEquals("d", gate.finish()?.name)
        // Both slots were handed over, not closed.
        assertEquals(2, gate.activeCount)
        assertEquals(0, gate.waitingCount)
    }

    @Test
    fun queueIsCappedAndRefusalKeepsTheWaitingOnes() {
        val gate = SaveWorkGate(maxActive = 1, maxWaiting = 2)
        assertEquals(SaveWorkGate.Submit.RUN, gate.submit(job("a")))
        assertEquals(SaveWorkGate.Submit.QUEUED, gate.submit(job("b")))
        assertEquals(SaveWorkGate.Submit.QUEUED, gate.submit(job("c")))
        assertEquals(SaveWorkGate.Submit.FULL, gate.submit(job("d")))
        assertEquals(2, gate.waitingCount)
        assertEquals("b", gate.finish()?.name)
    }

    @Test
    fun finishingWithNothingWaitingClosesTheSlot() {
        val gate = SaveWorkGate(maxActive = 1, maxWaiting = 2)
        assertEquals(SaveWorkGate.Submit.RUN, gate.submit(job("a")))
        assertNull(gate.finish())
        assertEquals(0, gate.activeCount)
        assertEquals(SaveWorkGate.Submit.RUN, gate.submit(job("b")))
    }

    @Test
    fun extraFinishesNeverDriveTheCountNegative() {
        val gate = SaveWorkGate(maxActive = 1, maxWaiting = 2)
        assertNull(gate.finish())
        assertNull(gate.finish())
        assertEquals(0, gate.activeCount)
        assertEquals(SaveWorkGate.Submit.RUN, gate.submit(job("a")))
        assertEquals(1, gate.activeCount)
    }

    @Test
    fun clearDropsWaitingButRunningJobsKeepTheirSlots() {
        val gate = SaveWorkGate(maxActive = 1, maxWaiting = 2)
        gate.submit(job("a"))
        gate.submit(job("b"))
        gate.clear()
        assertEquals(0, gate.waitingCount)
        assertEquals(1, gate.activeCount)
        // The running job still holds the only slot.
        assertEquals(SaveWorkGate.Submit.QUEUED, gate.submit(job("c")))
        assertEquals("c", gate.finish()?.name)
    }
}
