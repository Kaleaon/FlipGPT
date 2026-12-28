package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the blob double-delivery rule: the same payload inside
 * the window is one download, a different payload of the same
 * length is a second download that must save, and the same
 * payload after the window is the user saving it again.
 */
class BlobDedupTest {

    private fun payload(fill: Char, length: Int = 5_000): String =
        "data:image/png;base64," + fill.toString().repeat(length)

    @Test
    fun samePayloadFingerprintsTheSame() {
        assertEquals(
            BlobDedup.fingerprint(payload('A')),
            BlobDedup.fingerprint(payload('A')),
        )
    }

    @Test
    fun differentPayloadOfSameLengthFingerprintsDifferently() {
        assertEquals(payload('A').length, payload('B').length)
        assertNotEquals(
            BlobDedup.fingerprint(payload('A')),
            BlobDedup.fingerprint(payload('B')),
        )
    }

    @Test
    fun differenceNearTheEndIsSeen() {
        val first = payload('A')
        val second = first.dropLast(1) + 'B'
        assertEquals(first.length, second.length)
        assertNotEquals(
            BlobDedup.fingerprint(first),
            BlobDedup.fingerprint(second),
        )
    }

    @Test
    fun shortPayloadsStillFingerprint() {
        assertEquals(
            BlobDedup.fingerprint("data:,a"),
            BlobDedup.fingerprint("data:,a"),
        )
        assertNotEquals(
            BlobDedup.fingerprint("data:,a"),
            BlobDedup.fingerprint("data:,b"),
        )
    }

    @Test
    fun repeatInsideWindowIsDuplicate() {
        val print = BlobDedup.fingerprint(payload('A'))
        assertTrue(BlobDedup.isDuplicate(10_000, print, 10_000, print))
        assertTrue(
            BlobDedup.isDuplicate(
                10_000, print, 10_000 + BlobDedup.WINDOW_MS - 1, print,
            ),
        )
    }

    @Test
    fun differentPayloadInsideWindowIsNotDuplicate() {
        assertFalse(
            BlobDedup.isDuplicate(
                10_000,
                BlobDedup.fingerprint(payload('A')),
                10_500,
                BlobDedup.fingerprint(payload('B')),
            ),
        )
    }

    @Test
    fun repeatAfterWindowSavesAgain() {
        val print = BlobDedup.fingerprint(payload('A'))
        assertFalse(
            BlobDedup.isDuplicate(
                10_000, print, 10_000 + BlobDedup.WINDOW_MS, print,
            ),
        )
    }

    @Test
    fun firstDeliveryIsNeverDuplicate() {
        // Downloads starts lastSaveAt one window before boot and
        // the fingerprint unset; neither may swallow a first save.
        assertFalse(
            BlobDedup.isDuplicate(
                -BlobDedup.WINDOW_MS, 0, 0,
                BlobDedup.fingerprint(payload('A')),
            ),
        )
    }
}
