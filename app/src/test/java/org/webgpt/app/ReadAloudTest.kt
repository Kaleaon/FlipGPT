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
    fun tableRowsAreSpokenWithTheirHeaders() {
        val spoken = ReadAloud.tableForSpeech(
            "Name\tColor\nApple\tred\nPear\tgreen."
        )
        assertEquals(
            "Columns: Name, Color.\n" +
                "Row 1: Name: Apple, Color: red.\n" +
                "Row 2: Name: Pear, Color: green.",
            spoken,
        )
        assertEquals("", ReadAloud.tableForSpeech(null))
        assertEquals("", ReadAloud.tableForSpeech("  \n\t\n"))
    }

    @Test
    fun tableEmptyCellsAndExtraCellsDoNotBreakSpeech() {
        // A blank cell is skipped, a cell past the last header and
        // one under a blank header are spoken on their own, and an
        // all-blank row does not consume a row number.
        val spoken = ReadAloud.tableForSpeech(
            "Name\t\tNote\nApple\t\tcrisp\textra\n\t\t\nPear\tyellow\t"
        )
        assertEquals(
            "Columns: Name, Note.\n" +
                "Row 1: Name: Apple, Note: crisp, extra.\n" +
                "Row 2: Name: Pear, yellow.",
            spoken,
        )
        // A one-row table is just its cells, no invented headers.
        assertEquals(
            "Apple, red.",
            ReadAloud.tableForSpeech("Apple\tred"),
        )
    }

    @Test
    fun quoteIsFramedForTheVoice() {
        val spoken = ReadAloud.quoteForSpeech(
            "> To be, or not to be\n> \u2014 Hamlet"
        )
        assertEquals(
            "Quote: To be, or not to be.\n\u2014 Hamlet.\nEnd of quote.",
            spoken,
        )
        assertEquals("", ReadAloud.quoteForSpeech(null))
        assertEquals("", ReadAloud.quoteForSpeech("> \n>  "))
        // Existing ending punctuation is kept, not doubled.
        assertEquals(
            "Quote: Really?\nEnd of quote.",
            ReadAloud.quoteForSpeech("> Really?"),
        )
        // The frame survives the markup stripping in chunks().
        assertTrue(
            ReadAloud.chunks(spoken).joinToString(" ")
                .startsWith("Quote: To be")
        )
    }

    @Test
    fun codeBlockIsReadLineByLineWithIndentation() {
        val spoken = ReadAloud.codeForSpeech(
            "def greet(name):\n    return `hi` + name\n\n# done"
        )
        assertEquals(
            "Code block, 4 lines:\n" +
                "Line 1: def greet(name):.\n" +
                "Line 2, indent 4: return backtick hi backtick + name.\n" +
                "Line 3: blank line.\n" +
                "Line 4: # done.\n" +
                "End of code.",
            spoken,
        )
        assertEquals("", ReadAloud.codeForSpeech(null))
        assertEquals("", ReadAloud.codeForSpeech("  \n\n"))
        // A tab counts as four spaces of indent; one line is singular.
        assertEquals(
            "Code block, 1 line:\nLine 1, indent 4: x = 1.\nEnd of code.",
            ReadAloud.codeForSpeech("\tx = 1\n"),
        )
        // The line-number prefix keeps a comment line from being
        // stripped as a markdown heading by chunks().
        assertTrue(
            ReadAloud.chunks(spoken).joinToString(" ")
                .contains("Line 4: # done.")
        )
    }

    @Test
    fun readingSpeedCyclesAndSanitizes() {
        assertEquals(115, ReadAloud.nextRatePercent(100))
        assertEquals(75, ReadAloud.nextRatePercent(150))
        assertEquals(90, ReadAloud.nextRatePercent(75))
        // A stored value that is not a menu step reads as normal,
        // so cycling from it goes to the step above normal.
        assertEquals(100, ReadAloud.sanitizeRatePercent(42))
        assertEquals(115, ReadAloud.nextRatePercent(42))
        assertEquals(1.0f, ReadAloud.rateMultiplier(100), 0.001f)
        assertEquals(0.75f, ReadAloud.rateMultiplier(75), 0.001f)
        assertEquals(1.0f, ReadAloud.rateMultiplier(999), 0.001f)
    }

    @Test
    fun readingPitchCyclesAndSanitizes() {
        assertEquals(115, ReadAloud.nextPitchPercent(100))
        assertEquals(75, ReadAloud.nextPitchPercent(130))
        assertEquals(90, ReadAloud.nextPitchPercent(75))
        assertEquals(100, ReadAloud.sanitizePitchPercent(42))
        assertEquals(115, ReadAloud.nextPitchPercent(42))
        assertEquals(1.0f, ReadAloud.pitchMultiplier(100), 0.001f)
        assertEquals(0.75f, ReadAloud.pitchMultiplier(75), 0.001f)
        assertEquals(1.3f, ReadAloud.pitchMultiplier(130), 0.001f)
        assertEquals(1.0f, ReadAloud.pitchMultiplier(999), 0.001f)
    }

    @Test
    fun paragraphsMergeUntilTheLimit() {
        val chunks = ReadAloud.chunks("One.\n\nTwo.\n\nThree.", maxLength = 10)
        assertEquals(listOf("One. Two.", "Three."), chunks)
    }

    @Test
    fun utteranceIdsRoundTripAndForeignIdsAreRefused() {
        assertEquals(3 to 7, ReadAloud.parseUtteranceId(ReadAloud.utteranceId(3, 7)))
        assertEquals(0 to 0, ReadAloud.parseUtteranceId(ReadAloud.utteranceId(0, 0)))
        assertEquals(null, ReadAloud.parseUtteranceId(null))
        assertEquals(null, ReadAloud.parseUtteranceId(""))
        assertEquals(null, ReadAloud.parseUtteranceId("flipgpt-read-1"))
        assertEquals(null, ReadAloud.parseUtteranceId("other-read-1-2"))
        assertEquals(null, ReadAloud.parseUtteranceId("flipgpt-read-x-2"))
        assertEquals(null, ReadAloud.parseUtteranceId("flipgpt-read-1--2"))
    }

    @Test
    fun skipMovesOnePartAndForwardFromTheLastEndsIt() {
        assertEquals(1, ReadAloud.skipIndex(5, 2, -1))
        assertEquals(3, ReadAloud.skipIndex(5, 2, 1))
        // Back from the first part restarts it (missed opening).
        assertEquals(0, ReadAloud.skipIndex(5, 0, -1))
        // Forward from the last part has nowhere to land.
        assertEquals(null, ReadAloud.skipIndex(5, 4, 1))
        assertEquals(null, ReadAloud.skipIndex(1, 0, 1))
        assertEquals(0, ReadAloud.skipIndex(1, 0, -1))
        assertEquals(null, ReadAloud.skipIndex(0, 0, 1))
        assertEquals(null, ReadAloud.skipIndex(5, 2, 0))
        // A stale index is clamped before stepping.
        assertEquals(3, ReadAloud.skipIndex(5, 99, -1))
    }

    @Test
    fun defaultPartsStayShortEnoughToSkipBy() {
        val chunks = ReadAloud.chunks("A sentence worth hearing. ".repeat(80))
        assertTrue(chunks.size > 1)
        for (chunk in chunks) {
            assertTrue(chunk.length <= ReadAloud.MAX_CHUNK)
        }
    }

    @Test
    fun resumeRestartsThePausedChunkClampedIntoRange() {
        assertEquals(0, ReadAloud.resumeIndex(0, 3))
        assertEquals(0, ReadAloud.resumeIndex(5, -2))
        assertEquals(2, ReadAloud.resumeIndex(5, 2))
        assertEquals(4, ReadAloud.resumeIndex(5, 99))
    }

    @Test
    fun formulaIsSpokenAsMathsNotLatex() {
        assertEquals("", ReadAloud.formulaForSpeech(null))
        assertEquals("", ReadAloud.formulaForSpeech("  "))
        assertEquals(
            "Formula: E equals mc squared.",
            ReadAloud.formulaForSpeech("\$E = mc^2\$"),
        )
        assertEquals(
            "Formula: open bracket a plus b close bracket over " +
                "open bracket c close bracket.",
            ReadAloud.formulaForSpeech("$$\\frac{a+b}{c}$$"),
        )
        assertEquals(
            "Formula: open bracket 1 close bracket over " +
                "open bracket 2 close bracket.",
            ReadAloud.formulaForSpeech("\\frac12"),
        )
        assertEquals(
            "Formula: square root of open bracket x squared plus " +
                "y squared close bracket.",
            ReadAloud.formulaForSpeech("\\sqrt{x^2 + y^2}"),
        )
        assertEquals(
            "Formula: alpha times beta less than or equal to pi.",
            ReadAloud.formulaForSpeech("\\alpha \\times \\beta \\leq \\pi"),
        )
        assertEquals(
            "Formula: x sub i plus x sub max to the power minus 1.",
            ReadAloud.formulaForSpeech("x_i + x_{max}^{-1}"),
        )
        assertEquals(
            "Formula: 90 degrees.",
            ReadAloud.formulaForSpeech("90^\\circ"),
        )
        assertEquals(
            "Formula: rank open bracket A close bracket.",
            ReadAloud.formulaForSpeech("\\operatorname{rank}(A)"),
        )
        // A fraction nested in a root is expanded too.
        assertEquals(
            "Formula: square root of open bracket open bracket a " +
                "close bracket over open bracket b close bracket " +
                "close bracket.",
            ReadAloud.formulaForSpeech("\\sqrt{\\frac{a}{b}}"),
        )
    }
    @Test
    fun chatTurnsAreSpokenWithWhoSaidThem() {
        assertEquals("", ReadAloud.chatForSpeech(null))
        assertEquals("", ReadAloud.chatForSpeech("  "))
        assertEquals(
            "You said:\nHello there.\n\n" +
                "ChatGPT said:\nHi. How can I help?",
            ReadAloud.chatForSpeech(
                "You:\nHello there.\n\nChatGPT:\nHi. How can I help?"
            ),
        )
        // The too-long note is spoken plainly, not as share wording.
        assertEquals(
            "Earlier messages omitted: this chat is too long " +
                "to read whole.\n\nChatGPT said:\nThe newest part.",
            ReadAloud.chatForSpeech(
                "[Earlier messages omitted: chat too long to " +
                    "share whole]\n\nChatGPT:\nThe newest part."
            ),
        )
        // No turn labels: returned as written.
        assertEquals(
            "Just some text.",
            ReadAloud.chatForSpeech("Just some text."),
        )
        // A label mid-paragraph is message text, not a turn.
        assertEquals(
            "He wrote:\nYou:\nhello",
            ReadAloud.chatForSpeech("He wrote:\nYou:\nhello"),
        )
    }
    @Test
    fun linkIsSpokenAsSiteAndPageNotRawAddress() {
        assertEquals("", ReadAloud.linkForSpeech(null))
        assertEquals("", ReadAloud.linkForSpeech("  "))
        assertEquals("", ReadAloud.linkForSpeech("javascript:alert(1)"))
        assertEquals(
            "Link to en dot wikipedia dot org. Page: wiki, Flip phone.",
            ReadAloud.linkForSpeech(
                "https://en.wikipedia.org/wiki/Flip_phone"
            ),
        )
        assertEquals(
            "Link to example dot com.",
            ReadAloud.linkForSpeech("https://example.com/"),
        )
        // Sign-in details and the query string are never spoken.
        assertEquals(
            "Link to example dot com. Page: account. " +
                "With extra details after the address.",
            ReadAloud.linkForSpeech(
                "https://user:secret@example.com/account?token=abc#top"
            ),
        )
        assertEquals(
            "Link to my hyphen site dot example dot com, port 8080. " +
                "Page: a b, file dot pdf.",
            ReadAloud.linkForSpeech(
                "http://my-site.example.com:8080/a-b/file.pdf"
            ),
        )
        assertEquals(
            "Email link: joe at example dot com.",
            ReadAloud.linkForSpeech("mailto:joe@example.com?subject=Hi"),
        )
        assertEquals(
            "Phone link: +1 309 555 0100.",
            ReadAloud.linkForSpeech("tel:+1-309-555-0100"),
        )
    }

}
