package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadsLinkTest {

    @Test
    fun downloadsAppIsTriedBeforeTheFolderPicker() {
        assertEquals(
            listOf(
                "android.intent.action.VIEW_DOWNLOADS",
                "android.intent.action.OPEN_DOCUMENT_TREE",
            ),
            DownloadsLink.actions(27),
        )
    }

    @Test
    fun folderPickerNeedsApi21() {
        assertEquals(
            listOf("android.intent.action.VIEW_DOWNLOADS"),
            DownloadsLink.actions(20),
        )
        assertEquals(2, DownloadsLink.actions(21).size)
    }

    @Test
    fun noActionIsTriedTwice() {
        val actions = DownloadsLink.actions(34)
        assertEquals(actions.size, actions.toSet().size)
    }
}
