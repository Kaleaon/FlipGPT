package org.webgpt.app

/**
 * Print-job name for "Print / save chat as PDF", kept pure for JVM
 * tests. Android's print screen uses this name for the job and as
 * the suggested PDF filename, so it carries the chat's title when
 * the page provides a usable one — a folder of saved PDFs stays
 * tellable apart on a keypad file list, same as Save chat as text.
 */
internal object PrintChat {

    /** Long titles are cut so the job name stays a name, not a page. */
    const val MAX_TITLE_CHARS = 64

    fun jobName(title: String?): String {
        val clean = title.orEmpty()
            .map { ch ->
                when {
                    ch.isLetterOrDigit() || ch == '-' || ch == '_' -> ch
                    else -> ' '
                }
            }
            .joinToString("")
            .replace(Regex(" +"), " ")
            .trim()
            .trim('-', '_', '.', ' ')
            .take(MAX_TITLE_CHARS)
            .trimEnd('-', '_', '.', ' ')
        // A generic page title names no chat; the plain name is
        // clearer than filing it under the product name twice.
        val usable = clean.takeIf {
            it.isNotEmpty() && !it.equals("ChatGPT", ignoreCase = true) &&
                !it.equals("FlipGPT", ignoreCase = true)
        }
        return if (usable == null) "FlipGPT chat" else "FlipGPT - $usable"
    }
}
