package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageJumpTest {

    @Test
    fun plainNumberParses() {
        assertEquals(1, MessageJump.parse("1"))
        assertEquals(40, MessageJump.parse("40"))
        assertEquals(123, MessageJump.parse(" 123 "))
    }

    @Test
    fun leadingZerosAreTheSameMessage() {
        assertEquals(7, MessageJump.parse("007"))
        assertEquals(10, MessageJump.parse("010"))
    }

    @Test
    fun blankZeroAndNonDigitsAreRefused() {
        assertNull(MessageJump.parse(null))
        assertNull(MessageJump.parse(""))
        assertNull(MessageJump.parse("   "))
        assertNull(MessageJump.parse("0"))
        assertNull(MessageJump.parse("000"))
        assertNull(MessageJump.parse("-3"))
        assertNull(MessageJump.parse("3a"))
        assertNull(MessageJump.parse("1.5"))
    }

    @Test
    fun hugeNumberCapsInsteadOfOverflowing() {
        assertEquals(MessageJump.MAX_REQUEST, MessageJump.parse("999999"))
        assertEquals(MessageJump.MAX_REQUEST, MessageJump.parse("9999999"))
        assertEquals(
            MessageJump.MAX_REQUEST,
            MessageJump.parse("12345678901234567890"),
        )
    }
}
