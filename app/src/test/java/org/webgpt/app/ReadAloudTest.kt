package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadAloudTest {

    @Test
    fun blankTextSaysNothing() {
        assertTrue(ReadAloud.chunks(null).isEmpty())
        assertTrue(ReadAloud.chunks("  \n\n ").isEmpty())
        assertTrue(ReadAloud.chunks("```\n```").isEmpty())
    }

    @Test
    fun shortReplyIsOneChunk() {
        assertEquals(
            listOf("The answer is forty two."),
            ReadAloud.chunks("The answer is forty two."),
        )
    }

    @Test
    fun markdownMarkupIsNotSpoken() {
        val spoken = ReadAloud.chunks(
            "## Heading\n\n- **bold** and `code`\n- see [the docs](https://example.com)\n\n> quoted line"
        ).joinToString(" ")
        assertEquals(
            "Heading bold and code see the docs quoted line",
            spoken,
        )
    }

    @Test
    fun longReplyCutsAtSentenceEndsWithinLimit() {
        val sentence = "This sentence is here to fill the window. "
        val chunks = ReadAloud.chunks(sentence.repeat(60), maxLength = 200)
        assertTrue(chunks.size > 1)
        for (chunk in chunks) {
            assertTrue(chunk.length <= 200)
            assertTrue(chunk.endsWith("."))
        }
    }

    @Test
    fun oneVeryLongWordStillChunks() {
        val chunks = ReadAloud.chunks("x".repeat(250), maxLength = 100)
        assertEquals(listOf(100, 100, 50), chunks.map { it.length })
    }

    @Test
    fun listItemsBecomeSpokenSentences() {
        assertEquals(
            "Apples.\nOranges!",
            ReadAloud.listForSpeech("- Apples\n- Oranges!"),
        )
        assertEquals("", ReadAloud.listForSpeech(null))
        assertEquals("", ReadAloud.listForSpeech("  \n "))
    }

    @Test
    fun listStepNumbersAndTickBoxesAreSpoken() {
        val spoken = ReadAloud.listForSpeech(
            "1. [x] Boil the water\n2. [ ] Add the tea\n  - wait four minutes"
        )
        assertEquals(
            "1: Done: Boil the water.\n2: To do: Add the tea.\n" +
                "wait four minutes.",
            spoken,
        )
        // The numbers survive the markup stripping in chunks().
        assertTrue(
            ReadAloud.chunks(spoken).joinToString(" ")
                .contains("1: Done: Boil the water.")
        )
    }

    @Test
    fun paragraphsMergeUntilTheLimit() {
        val chunks = ReadAloud.chunks("One.\n\nTwo.\n\nThree.", maxLength = 10)
        assertEquals(listOf("One. Two.", "Three."), chunks)
    }
}
