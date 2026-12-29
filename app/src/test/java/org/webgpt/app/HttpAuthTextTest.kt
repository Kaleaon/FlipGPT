package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpAuthTextTest {

    @Test
    fun ordinaryRealmIsShownAsSent() {
        assertEquals("Members only", HttpAuthText.realm("Members only"))
        assertEquals("Members only", HttpAuthText.realm("  Members only  "))
    }

    @Test
    fun missingRealmIsEmpty() {
        assertEquals("", HttpAuthText.realm(null))
        assertEquals("", HttpAuthText.realm(""))
        assertEquals("", HttpAuthText.realm("   "))
    }

    @Test
    fun controlAndDirectionSpoofingCharactersAreStripped() {
        assertEquals(
            "ab",
            HttpAuthText.realm("a\u0007\u202E\u2066b"),
        )
    }

    @Test
    fun longRealmIsCappedWithAnEllipsis() {
        val shown = HttpAuthText.realm("x".repeat(500))
        assertEquals(HttpAuthText.MAX_REALM_CHARS + 1, shown.length)
        assertTrue(shown.endsWith("…"))
    }

    @Test
    fun capDoesNotSplitASurrogatePair() {
        val raw = "x".repeat(HttpAuthText.MAX_REALM_CHARS - 1) + "\uD83D\uDE00" + "yyyy"
        val shown = HttpAuthText.realm(raw)
        assertTrue(shown.endsWith("…"))
        assertTrue(shown.none { Character.isHighSurrogate(it) })
    }
}
