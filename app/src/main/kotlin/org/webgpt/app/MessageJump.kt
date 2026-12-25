package org.webgpt.app

/**
 * The number typed into Go to message number. Next/Previous message
 * steps one turn at a time, so a long chat needs a direct route to
 * message N (Where am I reports the number to type back). Pure
 * logic, JVM-tested; the dialog and the page jump live in
 * KeypadLayer.
 */
internal object MessageJump {

    /**
     * Largest number handed to the page. Anything bigger is still a
     * real request to go far forward, so it is capped here and the
     * page clamps it to the last message instead of the typed
     * digits overflowing an Int.
     */
    const val MAX_REQUEST = 999_999

    /**
     * Message number from the typed text (1 is the first), or null
     * when there is no usable number: blank, zero, or anything that
     * is not digits. Leading zeros are fine ("007" is message 7).
     */
    fun parse(raw: String?): Int? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || !text.all { it.isDigit() }) return null
        val digits = text.trimStart('0')
        if (digits.isEmpty()) return null
        if (digits.length > 6) return MAX_REQUEST
        return digits.toInt().takeIf { it >= 1 }
    }
}
