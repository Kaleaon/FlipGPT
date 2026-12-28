package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins the newest-share-wins rule: starting a share supersedes
 * every earlier copy, and teardown supersedes whatever is in
 * flight, so a slow older file can never land over a newer one.
 */
class LatestShareInTest {

    @Test
    fun firstShareIsCurrent() {
        val gate = LatestShareIn()
        assertEquals(true, gate.isCurrent(gate.begin()))
    }

    @Test
    fun newerShareSupersedesTheOlder() {
        val gate = LatestShareIn()
        val first = gate.begin()
        val second = gate.begin()
        assertEquals(false, gate.isCurrent(first))
        assertEquals(true, gate.isCurrent(second))
    }

    @Test
    fun onlyTheNewestOfManyIsCurrent() {
        val gate = LatestShareIn()
        val tokens = (1..5).map { gate.begin() }
        assertEquals(listOf(false, false, false, false, true), tokens.map(gate::isCurrent))
    }

    @Test
    fun invalidateSupersedesWhateverIsInFlight() {
        val gate = LatestShareIn()
        val token = gate.begin()
        gate.invalidate()
        assertEquals(false, gate.isCurrent(token))
        // A share started after teardown is current again.
        assertEquals(true, gate.isCurrent(gate.begin()))
    }

    @Test
    fun unknownTokenIsNeverCurrent() {
        val gate = LatestShareIn()
        gate.begin()
        assertEquals(false, gate.isCurrent(0L))
        assertEquals(false, gate.isCurrent(-1L))
    }
}
