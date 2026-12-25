package org.webgpt.app

/**
 * Preparing a reply for the phone's speech voice. A keypad phone's
 * screen is small and scrolling a long answer with Up/Down is slow,
 * so the menu can read the newest reply aloud instead. The page hands
 * over markdown-ish text; this strips the markup a voice would read
 * out literally ("hash hash", "star star") and cuts the result into
 * chunks well under the speech engine's input limit, preferring
 * sentence ends so the voice does not stop mid-thought. Pure logic,
 * JVM-tested; the engine itself lives in KeypadLayer.
 */
internal object ReadAloud {

    /**
     * Chunk ceiling; the engine limit is ~4000, but a part is also
     * the unit Pause resumes from and Skip in reading moves by, so
     * parts stay short (roughly twenty seconds of speech) instead of
     * a whole long answer in one part.
     */
    const val MAX_CHUNK = 300

    /** Reading speeds the menu cycles through, as percent of normal. */
    val RATE_PERCENTS = listOf(75, 90, 100, 115, 130, 150)
    const val DEFAULT_RATE_PERCENT = 100

    /** A stored speed that is not a menu step falls back to normal. */
    fun sanitizeRatePercent(percent: Int): Int =
        if (percent in RATE_PERCENTS) percent else DEFAULT_RATE_PERCENT

    /** Next menu speed up, wrapping from fastest back to slowest. */
    fun nextRatePercent(percent: Int): Int {
        val index = RATE_PERCENTS.indexOf(sanitizeRatePercent(percent))
        return RATE_PERCENTS[(index + 1) % RATE_PERCENTS.size]
    }

    /** Engine multiplier for a stored speed (100 percent = 1.0). */
    fun rateMultiplier(percent: Int): Float =
        sanitizeRatePercent(percent) / 100f

    /** Reading pitches the menu cycles through, as percent of normal. */
    val PITCH_PERCENTS = listOf(75, 90, 100, 115, 130)
    const val DEFAULT_PITCH_PERCENT = 100

    /** A stored pitch that is not a menu step falls back to normal. */
    fun sanitizePitchPercent(percent: Int): Int =
        if (percent in PITCH_PERCENTS) percent else DEFAULT_PITCH_PERCENT

    /** Next menu pitch up, wrapping from highest back to lowest. */
    fun nextPitchPercent(percent: Int): Int {
        val index = PITCH_PERCENTS.indexOf(sanitizePitchPercent(percent))
        return PITCH_PERCENTS[(index + 1) % PITCH_PERCENTS.size]
    }

    /** Engine multiplier for a stored pitch (100 percent = 1.0). */
    fun pitchMultiplier(percent: Int): Float =
        sanitizePitchPercent(percent) / 100f

    /**
     * Utterance id for one queued chunk. The generation changes every
     * time speech is (re)queued, so callbacks from utterances flushed
     * by a pause or stop can be told apart from the live reading and
     * ignored instead of clearing its place.
     */
    fun utteranceId(generation: Int, index: Int): String =
        "flipgpt-read-$generation-$index"

    /** Generation + chunk index from [utteranceId]; null if foreign. */
    fun parseUtteranceId(id: String?): Pair<Int, Int>? {
        val parts = id?.split("-") ?: return null
        if (parts.size != 4 || parts[0] != "flipgpt" || parts[1] != "read") {
            return null
        }
        val generation = parts[2].toIntOrNull() ?: return null
        val index = parts[3].toIntOrNull() ?: return null
        if (generation < 0 || index < 0) return null
        return generation to index
    }

    /**
     * Chunk a resumed reading restarts from: the chunk that was being
     * spoken when it paused (the engine cannot resume mid-chunk, so
     * that part is heard again from its start), clamped into range.
     */
    fun resumeIndex(chunkCount: Int, currentIndex: Int): Int =
        if (chunkCount <= 0) 0 else currentIndex.coerceIn(0, chunkCount - 1)

    /**
     * Part a Skip in reading lands on, or null when skipping forward
     * from the last part (the reading is over). Skipping back from
     * the first part restarts that part, so a missed opening can be
     * heard again. A zero step or no parts at all has nowhere to go.
     */
    fun skipIndex(chunkCount: Int, currentIndex: Int, delta: Int): Int? {
        if (chunkCount <= 0 || delta == 0) return null
        val target = resumeIndex(chunkCount, currentIndex) + delta
        return when {
            target < 0 -> 0
            target >= chunkCount -> null
            else -> target
        }
    }

    private val IMAGE = Regex("""!\[([^\]]*)\]\([^)]*\)""")
    private val LINK = Regex("""\[([^\]]+)\]\([^)]*\)""")
    private val HEADING = Regex("""^#{1,6}\s+""")
    private val QUOTE = Regex("""^>\s?""")
    private val BULLET = Regex("""^[-*+]\s+""")
    private val NUMBERED = Regex("""^\d+[.)]\s+""")
    private val RULE = Regex("""^[-*_]{3,}$""")
    private val WHITESPACE = Regex("""\s+""")

    /** Speakable chunks for [raw]; empty when there is nothing to say. */
    fun chunks(raw: String?, maxLength: Int = MAX_CHUNK): List<String> {
        val limit = maxLength.coerceAtLeast(1)
        val paragraphs = clean(raw)
            .split(Regex("""\n{2,}"""))
            .map { it.replace(WHITESPACE, " ").trim() }
            .filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        for (paragraph in paragraphs) {
            for (piece in splitLong(paragraph, limit)) {
                val last = out.lastOrNull()
                if (last != null && last.length + 1 + piece.length <= limit) {
                    out[out.lastIndex] = "$last $piece"
                } else {
                    out.add(piece)
                }
            }
        }
        return out
    }

    private val LIST_NUMBERED = Regex("""^(\d+)[.)]\s+(.*)$""")
    private val LIST_BULLET = Regex("""^[-*+]\s+(.*)$""")

    /**
     * A copied list ("- item", "3. item", "- [x] item", nested items
     * indented) rewritten for the voice. [clean] would strip the step
     * numbers a listener needs to follow along and run every item
     * into one breath, so here each item becomes its own sentence:
     * numbers are kept as "3: item.", tick boxes are spoken as
     * "Done:" / "To do:", and an item with no ending punctuation
     * gains a full stop so the voice pauses between items. The
     * result still goes through [chunks] for markup and length.
     */
    fun listForSpeech(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.lines().mapNotNull { line ->
            var text = line.trim()
            if (text.isEmpty()) return@mapNotNull null
            var prefix = ""
            val numbered = LIST_NUMBERED.matchEntire(text)
            if (numbered != null) {
                prefix = "${numbered.groupValues[1]}: "
                text = numbered.groupValues[2]
            } else {
                val bullet = LIST_BULLET.matchEntire(text)
                if (bullet != null) text = bullet.groupValues[1]
            }
            text = when {
                text.startsWith("[x] ") || text.startsWith("[X] ") ->
                    "Done: " + text.substring(4)
                text.startsWith("[ ] ") -> "To do: " + text.substring(4)
                else -> text
            }
            text = prefix + text
            text = text.trim()
            if (text.isEmpty()) {
                null
            } else if (text.last() in ".!?") {
                text
            } else {
                "$text."
            }
        }.joinToString("\n")
    }

    /**
     * A copied table (tab-separated rows, header row first — the
     * shape Copy table hands over) rewritten for the voice. Read
     * cell by cell, a table is just values with nothing saying
     * which column each belongs to, so the header row is announced
     * once and then paired with every cell: "Row 1: Name: Apple,
     * Color: red." Empty cells are skipped rather than spoken as
     * a blank, a cell past the last header (or under a blank one)
     * is spoken on its own, and a one-row table is just its cells.
     * The result still goes through [chunks] for markup and length.
     */
    fun tableForSpeech(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val rows = raw.lines().map { line ->
            line.split("\t").map { cell ->
                cell.replace(WHITESPACE, " ").trim()
                    .trimEnd('.', ',', ';', ':')
            }
        }.filter { row -> row.any { it.isNotEmpty() } }
        if (rows.isEmpty()) return ""
        if (rows.size == 1) {
            return rows[0].filter { it.isNotEmpty() }
                .joinToString(", ") + "."
        }
        val headers = rows[0]
        val spoken = mutableListOf<String>()
        val named = headers.filter { it.isNotEmpty() }
        if (named.isNotEmpty()) {
            spoken.add("Columns: " + named.joinToString(", ") + ".")
        }
        var rowNumber = 0
        for (row in rows.drop(1)) {
            val cells = row.mapIndexedNotNull { index, cell ->
                if (cell.isEmpty()) {
                    null
                } else {
                    val header = headers.getOrNull(index).orEmpty()
                    if (header.isEmpty()) cell else "$header: $cell"
                }
            }
            if (cells.isEmpty()) continue
            rowNumber++
            spoken.add("Row $rowNumber: " + cells.joinToString(", ") + ".")
        }
        return spoken.joinToString("\n")
    }

    /**
     * A copied quote (each line marked "> " — the shape Copy quote
     * hands over) rewritten for the voice. [clean] would strip the
     * marks and run the passage into the reply around it, so here
     * it is framed: "Quote: ..." up front and "End of quote."
     * after, each quoted line its own sentence so the voice pauses
     * where the passage breaks (an attribution line stays its own
     * sentence). The result still goes through [chunks] for markup
     * and length.
     */
    fun quoteForSpeech(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val lines = raw.lines().mapNotNull { line ->
            var text = line.trim()
            while (text == ">" || text.startsWith("> ")) {
                text = text.removePrefix(">").trim()
            }
            if (text.isEmpty()) {
                null
            } else if (text.last() in ".!?\u2026") {
                text
            } else {
                "$text."
            }
        }
        if (lines.isEmpty()) return ""
        return "Quote: " + lines.joinToString("\n") + "\nEnd of quote."
    }

    /**
     * A copied code block (raw lines, indentation kept — the shape
     * Copy code block hands over) rewritten for the voice. Read as
     * prose, code runs line into line with nothing saying where
     * one statement ends or how deep it nests, so here it is
     * framed ("Code block, N lines:" ... "End of code.") and each
     * line is announced with its number and, when indented, its
     * indent width; a blank line is spoken as one, so the shape
     * of the block can be followed by ear. The "Line N:" prefix
     * also keeps a line starting with "#", "-" or ">" from being
     * read as markup by [clean]; backticks are named, since
     * [clean] would otherwise drop them silently. The result
     * still goes through [chunks] for length.
     */
    fun codeForSpeech(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val lines = raw.trimEnd('\n', '\r').lines()
        if (lines.all { it.isBlank() }) return ""
        val spoken = lines.mapIndexed { index, line ->
            val text = line.trim()
            if (text.isEmpty()) {
                "Line ${index + 1}: blank line."
            } else {
                var indent = 0
                for (ch in line) {
                    if (ch == ' ') indent += 1
                    else if (ch == '\t') indent += 4
                    else break
                }
                val prefix = if (indent > 0) {
                    "Line ${index + 1}, indent $indent: "
                } else {
                    "Line ${index + 1}: "
                }
                val body = text.replace("`", " backtick ")
                    .replace(WHITESPACE, " ").trim()
                prefix + if (body.last() in ".!?") body else "$body."
            }
        }
        val count = if (lines.size == 1) {
            "1 line"
        } else {
            "${lines.size} lines"
        }
        return "Code block, $count:\n" + spoken.joinToString("\n") +
            "\nEnd of code."
    }

    /** Markdown stripped, paragraph breaks kept as blank lines. */
    fun clean(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val lines = raw.lines().mapNotNull { line ->
            var text = line.trim()
            if (text.startsWith("```")) return@mapNotNull null
            if (RULE.matches(text)) return@mapNotNull null
            text = HEADING.replace(text, "")
            text = QUOTE.replace(text, "")
            text = BULLET.replace(text, "")
            text = NUMBERED.replace(text, "")
            text = IMAGE.replace(text) { it.groupValues[1] }
            text = LINK.replace(text) { it.groupValues[1] }
            text.replace("**", "")
                .replace("__", "")
                .replace("~~", "")
                .replace("`", "")
                .trim()
        }
        return lines.joinToString("\n").trim()
    }

    /** One paragraph cut to [limit]-sized pieces at sentence/word ends. */
    private fun splitLong(text: String, limit: Int): List<String> {
        if (text.length <= limit) return listOf(text)
        val pieces = mutableListOf<String>()
        var rest = text
        while (rest.length > limit) {
            val cut = cutPoint(rest, limit)
            pieces.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) pieces.add(rest)
        return pieces.filter { it.isNotEmpty() }
    }

    /**
     * Where to cut [text] within the first [limit] characters: after
     * the last sentence end in the back half of the window if there is
     * one, else at the last space, else a hard cut at the limit (one
     * very long word still has to be spoken somehow).
     */
    private fun cutPoint(text: String, limit: Int): Int {
        var sentence = -1
        for (mark in charArrayOf('.', '!', '?')) {
            var at = text.lastIndexOf(mark, limit - 1)
            while (at > 0 && at + 1 < text.length && text[at + 1] != ' ') {
                at = text.lastIndexOf(mark, at - 1)
            }
            if (at > sentence) sentence = at
        }
        if (sentence >= limit / 3) return sentence + 1
        val space = text.lastIndexOf(' ', limit)
        if (space > 0) return space
        return limit
    }
}
