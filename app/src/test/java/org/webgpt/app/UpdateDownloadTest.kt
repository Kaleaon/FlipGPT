package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins the update-download size rules: the APK ceiling rules on
 * a roomy phone, the free-space limit rules on a tight one, and
 * the progress readout never passes 100.
 */
class UpdateDownloadTest {

    @Test
    fun roomyVolumeKeepsTheApkCeiling() {
        val usable = 4L * 1024 * 1024 * 1024
        assertEquals(UpdateDownload.MAX_APK_BYTES, UpdateDownload.limitFor(usable))
        assertEquals(false, UpdateDownload.shortOfRoom(UpdateDownload.limitFor(usable)))
    }

    @Test
    fun tightVolumeLowersTheLimitBelowTheCeiling() {
        // 20 MiB free: the free-space limit (nine tenths of it)
        // is well under the 100 MiB ceiling, so it decides.
        val usable = 20L * 1024 * 1024
        assertEquals(ShareCopy.limitFor(usable), UpdateDownload.limitFor(usable))
        assertEquals(true, UpdateDownload.shortOfRoom(UpdateDownload.limitFor(usable)))
    }

    @Test
    fun unreadableFreeSpaceLeavesTheCeilingInCharge() {
        assertEquals(UpdateDownload.MAX_APK_BYTES, UpdateDownload.limitFor(0L))
        assertEquals(UpdateDownload.MAX_APK_BYTES, UpdateDownload.limitFor(-1L))
    }

    @Test
    fun percentStaysWithinRange() {
        assertEquals(-1, UpdateDownload.percent(50L, 0L))
        assertEquals(-1, UpdateDownload.percent(50L, -1L))
        assertEquals(0, UpdateDownload.percent(0L, 100L))
        assertEquals(50, UpdateDownload.percent(50L, 100L))
        assertEquals(100, UpdateDownload.percent(100L, 100L))
        // Server understated its length: still arriving, but the
        // readout stops at 100 instead of climbing past it.
        assertEquals(100, UpdateDownload.percent(250L, 100L))
    }
}
