package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilePickTest {

    @Test
    fun noAcceptMeansAnythingWithCamera() {
        val plan = FilePick.plan(null, FilePick.MODE_OPEN, capture = false)
        assertEquals(listOf("*/*"), plan.mimeTypes)
        assertFalse(plan.allowMultiple)
        assertTrue(plan.offerCamera)
        assertFalse(plan.imagesOnly)
    }

    @Test
    fun documentAcceptSkipsCameraAndMultiple() {
        val plan = FilePick.plan(
            arrayOf("application/pdf", ".docx"), FilePick.MODE_OPEN, capture = false,
        )
        assertEquals(
            listOf(
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ),
            plan.mimeTypes,
        )
        assertFalse(plan.offerCamera)
        assertFalse(plan.allowMultiple)
    }

    @Test
    fun imageAcceptOffersCameraAndMultiple() {
        val plan = FilePick.plan(
            arrayOf("image/*"), FilePick.MODE_OPEN_MULTIPLE, capture = false,
        )
        assertEquals(listOf("image/*"), plan.mimeTypes)
        assertTrue(plan.offerCamera)
        assertTrue(plan.allowMultiple)
        assertTrue(plan.imagesOnly)
    }

    @Test
    fun pngOnlyDoesNotOfferJpegCamera() {
        val plan = FilePick.plan(arrayOf(".png"), FilePick.MODE_OPEN, capture = true)
        assertEquals(listOf("image/png"), plan.mimeTypes)
        assertFalse(plan.offerCamera)
        assertTrue(plan.imagesOnly)
    }

    @Test
    fun commaListsParametersAndDuplicatesNormalize() {
        val plan = FilePick.plan(
            arrayOf("IMAGE/PNG, image/jpeg;foo=bar", "image/png", "nonsense", ".unknownext"),
            FilePick.MODE_OPEN,
            capture = false,
        )
        assertEquals(listOf("image/png", "image/jpeg"), plan.mimeTypes)
        assertTrue(plan.offerCamera)
    }

    @Test
    fun wildcardCoversSpecificTypes() {
        val plan = FilePick.plan(
            arrayOf("image/*", "image/png", "text/plain"),
            FilePick.MODE_OPEN,
            capture = false,
        )
        assertEquals(listOf("image/*", "text/plain"), plan.mimeTypes)
    }

    @Test
    fun unusableAcceptFallsBackToAnything() {
        val plan = FilePick.plan(arrayOf("", "  ", ".unknownext"), 99, capture = false)
        assertEquals(listOf("*/*"), plan.mimeTypes)
        assertFalse(plan.allowMultiple)
    }
}
