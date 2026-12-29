package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pins the permission-request queue: the first request prompts,
 * later ones wait their turn instead of denying it, the cap counts
 * the active request too, and finishing, removing, or clearing
 * leaves the right request owed an answer.
 */
class PermissionQueueTest {

    @Test
    fun firstPromptsLaterOnesQueueInOrder() {
        val queue = PermissionQueue<String>()
        assertEquals(PermissionQueue.Add.PROMPT, queue.add("camera"))
        assertEquals(PermissionQueue.Add.QUEUED, queue.add("mic"))
        assertEquals(PermissionQueue.Add.QUEUED, queue.add("both"))
        assertEquals("camera", queue.activeItem)
        assertEquals("camera", queue.finishActive())
        assertEquals("mic", queue.activeItem)
        assertEquals("mic", queue.finishActive())
        assertEquals("both", queue.finishActive())
        assertNull(queue.activeItem)
        assertNull(queue.finishActive())
        assertEquals(0, queue.size)
    }

    @Test
    fun capCountsActiveAndRefusalKeepsTheWaitingOnes() {
        val queue = PermissionQueue<String>(maxWaiting = 2)
        assertEquals(PermissionQueue.Add.PROMPT, queue.add("camera"))
        assertEquals(PermissionQueue.Add.QUEUED, queue.add("mic"))
        assertEquals(PermissionQueue.Add.FULL, queue.add("both"))
        assertEquals(2, queue.size)
        assertEquals(listOf("camera", "mic"), queue.clear())
    }

    @Test
    fun removingActivePromotesNextRemovingWaitingKeepsActive() {
        val queue = PermissionQueue<String>()
        queue.add("camera")
        queue.add("mic")
        queue.add("both")
        assertEquals(false, queue.remove("mic"))
        assertEquals("camera", queue.activeItem)
        assertEquals(true, queue.remove("camera"))
        assertEquals("both", queue.activeItem)
        assertEquals(false, queue.remove("never queued"))
        assertEquals(1, queue.size)
    }

    @Test
    fun cancellingWaitingFreesItsSlotAndKeepsActive() {
        val queue = PermissionQueue<String>(maxWaiting = 2)
        queue.add("camera")
        queue.add("mic")
        assertEquals(PermissionQueue.Add.FULL, queue.add("both"))
        assertEquals(PermissionQueue.Cancel.WAITING, queue.cancel("mic"))
        assertEquals("camera", queue.activeItem)
        assertEquals(PermissionQueue.Add.QUEUED, queue.add("both"))
        assertEquals(listOf("camera", "both"), queue.clear())
    }

    @Test
    fun cancellingActivePromotesNextAndSecondCancelIsAbsent() {
        val queue = PermissionQueue<String>()
        queue.add("camera")
        queue.add("mic")
        assertEquals(PermissionQueue.Cancel.ACTIVE, queue.cancel("camera"))
        assertEquals("mic", queue.activeItem)
        assertEquals(PermissionQueue.Cancel.ABSENT, queue.cancel("camera"))
        assertEquals(PermissionQueue.Cancel.ABSENT, queue.cancel("never queued"))
        assertEquals(1, queue.size)
    }

    @Test
    fun clearReturnsEveryOwedAnswerAndEmpties() {
        val queue = PermissionQueue<String>()
        queue.add("camera")
        queue.add("mic")
        assertEquals(listOf("camera", "mic"), queue.clear())
        assertEquals(0, queue.size)
        assertEquals(PermissionQueue.Add.PROMPT, queue.add("again"))
    }
}
