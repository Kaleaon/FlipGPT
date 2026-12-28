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
        val usable = usableTitle(title)
        return if (usable == null) "FlipGPT chat" else "FlipGPT - $usable"
    }

    /** Same naming for one printed message; the message itself
     * never goes in the name, only the chat title does. */
    fun messageJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT message"
        } else {
            "FlipGPT message - $usable"
        }
    }

    /** Same naming for one printed code block; the code itself
     * never goes in the name, only the chat title does. */
    fun codeJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT code"
        } else {
            "FlipGPT code - $usable"
        }
    }

    /** Same naming for one printed table; the table itself
     * never goes in the name, only the chat title does. */
    fun tableJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT table"
        } else {
            "FlipGPT table - $usable"
        }
    }

    /** Same naming for one printed list; the list itself
     * never goes in the name, only the chat title does. */
    fun listJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT list"
        } else {
            "FlipGPT list - $usable"
        }
    }

    /** Same naming for one printed quote; the quote itself never
     * goes in the name, only the chat title does. */
    fun quoteJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT quote"
        } else {
            "FlipGPT quote - $usable"
        }
    }

    /** Same naming for one printed paragraph; the paragraph
     * itself never goes in the name, only the chat title does. */
    fun paragraphJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT paragraph"
        } else {
            "FlipGPT paragraph - $usable"
        }
    }

    /** Same naming for one printed formula; the formula itself
     * never goes in the name, only the chat title does. */
    fun formulaJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT formula"
        } else {
            "FlipGPT formula - $usable"
        }
    }

    /** Same naming for one printed section; the section itself
     * never goes in the name, only the chat title does. */
    fun sectionJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT section"
        } else {
            "FlipGPT section - $usable"
        }
    }

    /** Same naming for one printed heading; the heading itself
     * never goes in the name, only the chat title does. */
    fun headingJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT heading"
        } else {
            "FlipGPT heading - $usable"
        }
    }

    /** Same naming for one printed link address; the address
     * itself never goes in the name, only the chat title does. */
    fun linkJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT link"
        } else {
            "FlipGPT link - $usable"
        }
    }

    /** Same naming for a printed chat address; the address
     * itself never goes in the name, only the chat title does. */
    fun addressJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT address"
        } else {
            "FlipGPT address - $usable"
        }
    }

    /** Same naming for a printed draft; the draft itself never
     * goes in the name, only the chat title does. */
    fun draftJobName(title: String?): String {
        val usable = usableTitle(title)
        return if (usable == null) {
            "FlipGPT draft"
        } else {
            "FlipGPT draft - $usable"
        }
    }

    /**
     * Start line of each printed page, given every line's height
     * and the height that fits on one page. A line taller than a
     * whole page gets a page to itself rather than vanishing.
     */
    fun pageBreaks(lineHeights: List<Int>, pageHeight: Int): List<Int> {
        if (lineHeights.isEmpty() || pageHeight <= 0) return listOf(0)
        val starts = mutableListOf(0)
        var used = 0
        for ((index, height) in lineHeights.withIndex()) {
            if (used > 0 && used + height > pageHeight) {
                starts.add(index)
                used = 0
            }
            used += height
        }
        return starts
    }

    private fun usableTitle(title: String?): String? {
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
        return clean.takeIf {
            it.isNotEmpty() && !it.equals("ChatGPT", ignoreCase = true) &&
                !it.equals("FlipGPT", ignoreCase = true)
        }
    }
}
