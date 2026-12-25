package org.webgpt.app

/**
 * Ready-made message openers for the keypad menu. Typing a whole
 * opener ("Explain this simply:") is dozens of multi-tap presses
 * before the actual question starts, so the menu inserts one at
 * the cursor and typing continues from there. Every phrase ends
 * with a space so the words typed after it stay separate; the
 * page helper adds a leading space when the draft before the
 * cursor needs one.
 */
internal object StarterPhrases {

    val phrases: List<String> = listOf(
        "Explain this simply: ",
        "Summarize this: ",
        "Give me a short answer: ",
        "Step by step, how do I ",
        "Fix the spelling and grammar: ",
        "Write a polite reply to this: ",
        "Translate this to English: ",
        "What are the pros and cons of ",
    )

    /** Menu label for a phrase: the phrase itself, trailing space trimmed. */
    fun label(phrase: String): String = phrase.trim()
}
