package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StarterPhrasesTest {

    @Test
    fun phrasesAreUniqueOpenersReadyToTypeAfter() {
        val phrases = StarterPhrases.phrases
        assertTrue(phrases.size >= 6)
        assertEquals(phrases.size, phrases.toSet().size)
        for (phrase in phrases) {
            // Ends with a space so the next typed word stays separate,
            // never carries a line break (Enter sends on the page),
            // and stays short enough to read in one menu row.
            assertTrue(phrase, phrase.endsWith(" "))
            assertTrue(phrase, !phrase.contains("\n"))
            assertTrue(phrase, phrase.length <= 40)
            assertTrue(phrase, StarterPhrases.label(phrase).isNotEmpty())
            assertEquals(phrase.trim(), StarterPhrases.label(phrase))
        }
    }
}
