package org.webgpt.app

/**
 * Whether a form may be sent again, and settling that answer
 * exactly once. Plain Kotlin, so the rules can be checked without
 * Android.
 *
 * Going Back or Forward to a page that was the result of sending a
 * form makes the WebView ask whether to send it again. Neither
 * client used to override that callback, so the platform default
 * cancelled silently: the page the user was returning to simply
 * never loaded, with nothing said — on a keypad that reads as Back
 * doing nothing. Now the user is asked (see FormResubmitDialogs),
 * with "Don't send" highlighted, because sending again can repeat
 * whatever the form did: a message, an order, a payment.
 *
 * The WebView hands over two messages, one per answer, and exactly
 * one of them must be sent. [Settlement] is that guarantee: the
 * first answer wins and every later one — a button click racing
 * the right softkey, a dismissal while the activity goes away —
 * settles nothing. [Gate] keeps one question on screen at a time;
 * a second form asking behind it is not sent.
 */
internal object FormResubmission {

    /** The answer the user gave. */
    enum class Choice {
        /** Send the form again. */
        RESEND,

        /** Do not send it; the page is not loaded from the form. */
        DONT_RESEND,
    }

    /**
     * One question, answered once. [settle] returns the choice the
     * first time it is called and null afterwards, so the caller
     * sends exactly the message that answer stands for.
     */
    class Settlement {

        private var settled = false

        /** True once an answer has been given. */
        val isSettled: Boolean
            get() = settled

        fun settle(choice: Choice): Choice? {
            if (settled) return null
            settled = true
            return choice
        }
    }

    /** One question at a time; a second form behind it is not sent. */
    class Gate {

        private var showing = false

        /**
         * True when a question may go up; recording that it did is
         * part of asking, so a burst of forms behind it stays
         * unanswered by dialog and unsent.
         */
        fun tryShow(): Boolean {
            if (showing) return false
            showing = true
            return true
        }

        /** The question went away; the next form may ask. */
        fun dismissed() {
            showing = false
        }
    }
}
