package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pins the one-update-download-at-a-time rule: a second download
 * is refused while the first runs, finishing frees the slot for
 * the next, and a stale finish cannot free a newer download.
 */
class UpdateFlightTest {

    @Test
    fun firstDownloadStarts() {
        assertNotNull(UpdateFlight().tryBegin())
    }

    @Test
    fun secondDownloadIsRefusedWhileFirstRuns() {
        val flight = UpdateFlight()
        assertNotNull(flight.tryBegin())
        assertNull(flight.tryBegin())
        assertNull(flight.tryBegin())
    }

    @Test
    fun finishingFreesTheSlot() {
        val flight = UpdateFlight()
        val first = flight.tryBegin()!!
        flight.finish(first)
        assertNotNull(flight.tryBegin())
    }

    @Test
    fun staleFinishDoesNotFreeANewerDownload() {
        val flight = UpdateFlight()
        val first = flight.tryBegin()!!
        flight.finish(first)
        val second = flight.tryBegin()!!
        // The first download reporting late must not release the
        // second one's slot.
        flight.finish(first)
        assertNull(flight.tryBegin())
        flight.finish(second)
        assertNotNull(flight.tryBegin())
    }

    @Test
    fun unknownTokenFinishesNothing() {
        val flight = UpdateFlight()
        assertNotNull(flight.tryBegin())
        flight.finish(0L)
        flight.finish(-1L)
        assertNull(flight.tryBegin())
    }

    @Test
    fun tokensAreDistinctPerDownload() {
        val flight = UpdateFlight()
        val tokens = mutableSetOf<Long>()
        repeat(5) {
            val token = flight.tryBegin()!!
            assertEquals(true, tokens.add(token))
            flight.finish(token)
        }
    }
}
