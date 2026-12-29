package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskLabelTest {

    @Test
    fun chatTitleNamesTheTask() {
        assertEquals(
            "Fixing the bike — FlipGPT",
            TaskLabel.labelFor("Fixing the bike", "FlipGPT"),
        )
    }

    @Test
    fun blankOrMissingTitleFallsBackToAppName() {
        assertEquals("FlipGPT", TaskLabel.labelFor(null, "FlipGPT"))
        assertEquals("FlipGPT", TaskLabel.labelFor("", "FlipGPT"))
        assertEquals("FlipGPT", TaskLabel.labelFor("   \n\t ", "FlipGPT"))
    }

    @Test
    fun genericHomeTitleFallsBackToAppName() {
        assertEquals("FlipGPT", TaskLabel.labelFor("ChatGPT", "FlipGPT"))
        assertEquals("FlipGPT", TaskLabel.labelFor("chatgpt", "FlipGPT"))
        assertEquals("FlipGPT", TaskLabel.labelFor("FlipGPT", "FlipGPT"))
    }

    @Test
    fun siteSuffixThePageAddsIsNotSaidTwice() {
        assertEquals(
            "Fixing the bike — FlipGPT",
            TaskLabel.labelFor("Fixing the bike | ChatGPT", "FlipGPT"),
        )
        assertEquals(
            "Fixing the bike — FlipGPT",
            TaskLabel.labelFor("Fixing the bike - chatgpt", "FlipGPT"),
        )
        assertEquals(
            "Fixing the bike — FlipGPT",
            TaskLabel.labelFor("Fixing the bike — ChatGPT", "FlipGPT"),
        )
    }

    @Test
    fun chatNamedAfterTheSiteKeepsItsName() {
        assertEquals(
            "Notes on ChatGPT — FlipGPT",
            TaskLabel.labelFor("Notes on ChatGPT", "FlipGPT"),
        )
    }

    @Test
    fun whitespaceFoldsAndControlsDrop() {
        assertEquals(
            "Two lines here — FlipGPT",
            TaskLabel.labelFor("  Two\n lines\u0007   here  ", "FlipGPT"),
        )
    }

    @Test
    fun longTitleIsCappedWithAppNameWhole() {
        val label = TaskLabel.labelFor("x".repeat(200), "FlipGPT")
        assertTrue(label.length <= TaskLabel.MAX_LABEL_CHARS)
        assertTrue(label.endsWith("… — FlipGPT"))
    }

    @Test
    fun titleAtTheCapIsLeftWhole() {
        val title = "x".repeat(TaskLabel.MAX_LABEL_CHARS - " — FlipGPT".length)
        assertEquals("$title — FlipGPT", TaskLabel.labelFor(title, "FlipGPT"))
    }

    @Test
    fun cutInsideAnEmojiDropsTheDanglingHalf() {
        // Fill so the cap lands between the emoji's two chars.
        val room = TaskLabel.MAX_LABEL_CHARS - " — FlipGPT".length
        val title = "x".repeat(room - 2) + "\uD83D\uDE00" + "tail"
        val label = TaskLabel.labelFor(title, "FlipGPT")
        assertTrue(label.length <= TaskLabel.MAX_LABEL_CHARS)
        assertTrue(label.endsWith("… — FlipGPT"))
        assertTrue(label.none { it.isHighSurrogate() })
    }
}
