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

    /** Chunk ceiling; the engine limit is ~4000, smaller stops sooner. */
    const val MAX_CHUNK = 1000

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
