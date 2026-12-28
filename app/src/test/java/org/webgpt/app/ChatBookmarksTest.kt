package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBookmarksTest {

    private val chat = "https://chatgpt.com/c/abc-123"
    private val other = "https://chatgpt.com/c/def-456"

    @Test
    fun addPinsNewestFirstAndRoundTrips() {
        val (first, one) = ChatBookmarks.add(emptyList(), "Flip phones", chat)
        assertEquals(ChatBookmarks.AddResult.ADDED, first)
        val (second, two) = ChatBookmarks.add(one, "Second", other)
        assertEquals(ChatBookmarks.AddResult.ADDED, second)
        assertEquals(listOf(other, chat), two.map { it.url })
        assertEquals(two, ChatBookmarks.parse(ChatBookmarks.serialize(two)))
    }

    @Test
    fun duplicateAndUnusableAreRefused() {
        val (_, one) = ChatBookmarks.add(emptyList(), "Flip phones", chat)
        assertEquals(
            ChatBookmarks.AddResult.ALREADY,
            ChatBookmarks.add(one, "Again", chat).first,
        )
        assertEquals(
            ChatBookmarks.AddResult.UNUSABLE,
            ChatBookmarks.add(one, "Sign in", "https://chatgpt.com/auth/login?x=1").first,
        )
        assertEquals(
            ChatBookmarks.AddResult.UNUSABLE,
            ChatBookmarks.add(one, "Elsewhere", "https://example.com/c/abc").first,
        )
        assertEquals(
            ChatBookmarks.AddResult.UNUSABLE,
            ChatBookmarks.add(one, "Plain http", "http://chatgpt.com/c/abc").first,
        )
    }

    @Test
    fun fullListRefusesNewButKeepsExisting() {
        val full = (1..ChatBookmarks.MAX_BOOKMARKS).map {
            ChatBookmarks.Entry("Chat $it", "https://chatgpt.com/c/$it")
        }
        val (result, kept) = ChatBookmarks.add(full, "One more", chat)
        assertEquals(ChatBookmarks.AddResult.FULL, result)
        assertEquals(full, kept)
    }

    @Test
    fun titlesAreFlattenedCappedAndGenericSkipped() {
        assertEquals(
            ChatBookmarks.FALLBACK_TITLE,
            ChatBookmarks.sanitizeTitle("ChatGPT"),
        )
        assertEquals(
            ChatBookmarks.FALLBACK_TITLE,
            ChatBookmarks.sanitizeTitle(null),
        )
        assertEquals("a b c", ChatBookmarks.sanitizeTitle("a\nb\tc"))
        val long = ChatBookmarks.sanitizeTitle("x".repeat(200))
        assertTrue(long.length <= ChatBookmarks.MAX_TITLE_CHARS + 1)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun parseDropsJunkDuplicatesAndSignIn() {
        val stored = listOf(
            "Good\t$chat",
            "no tab here",
            "Sign in\thttps://chatgpt.com/auth/login",
            "Foreign\thttps://example.com/c/x",
            "Dupe\t$chat",
            "\t$other",
        ).joinToString("\n")
        assertEquals(
            listOf(ChatBookmarks.Entry("Good", chat)),
            ChatBookmarks.parse(stored),
        )
        assertEquals(emptyList<ChatBookmarks.Entry>(), ChatBookmarks.parse(null))
    }

    @Test
    fun removeTakesOnlyThatChat() {
        val (_, one) = ChatBookmarks.add(emptyList(), "Flip phones", chat)
        val (_, two) = ChatBookmarks.add(one, "Second", other)
        assertEquals(listOf(chat), ChatBookmarks.remove(two, other).map { it.url })
        assertEquals(two, ChatBookmarks.remove(two, "https://chatgpt.com/c/nope"))
    }

    @Test
    fun renameRetitlesInPlaceAndRefusesUnpinned() {
        val (_, one) = ChatBookmarks.add(emptyList(), "Flip phones", chat)
        val (_, two) = ChatBookmarks.add(one, "Second", other)
        val (renamed, kept) = ChatBookmarks.rename(two, chat, "  Keypad\nnotes  ")!!
        assertEquals("Keypad notes", renamed.title)
        assertEquals(listOf(other, chat), kept.map { it.url })
        assertEquals("Second", kept[0].title)
        assertEquals(kept, ChatBookmarks.parse(ChatBookmarks.serialize(kept)))
        assertNull(ChatBookmarks.rename(two, "https://chatgpt.com/c/nope", "X"))
        assertEquals(
            ChatBookmarks.FALLBACK_TITLE,
            ChatBookmarks.rename(two, chat, "ChatGPT")!!.first.title,
        )
    }

    @Test
    fun findMatchesOnlyThePinnedChat() {
        val (_, one) = ChatBookmarks.add(emptyList(), "Flip phones", chat)
        val (_, two) = ChatBookmarks.add(one, "Second", other)
        assertEquals("Flip phones", ChatBookmarks.find(two, chat)?.title)
        assertEquals("Second", ChatBookmarks.find(two, other)?.title)
        assertNull(ChatBookmarks.find(two, "https://chatgpt.com/c/nope"))
        assertNull(ChatBookmarks.find(two, "https://chatgpt.com/auth/login"))
        assertNull(ChatBookmarks.find(two, null))
        assertNull(ChatBookmarks.find(emptyList(), chat))
    }
}
