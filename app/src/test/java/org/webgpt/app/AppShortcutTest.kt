package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppShortcutTest {

    @Test
    fun newChatActionSpellingIsPinned() {
        // shortcuts.xml repeats this string literally; if either
        // side is renamed alone the shortcut silently stops
        // starting a new chat, so the spelling is pinned here.
        assertEquals(
            "org.flipgpt.app.action.NEW_CHAT",
            AppShortcut.ACTION_NEW_CHAT,
        )
    }

    @Test
    fun onlyTheExactShortcutActionCounts() {
        assertTrue(AppShortcut.isNewChat(AppShortcut.ACTION_NEW_CHAT))
        assertFalse(AppShortcut.isNewChat(null))
        assertFalse(AppShortcut.isNewChat(""))
        assertFalse(AppShortcut.isNewChat("android.intent.action.MAIN"))
        assertFalse(AppShortcut.isNewChat("android.intent.action.VIEW"))
        assertFalse(
            AppShortcut.isNewChat("org.flipgpt.app.action.NEW_CHAT2"),
        )
        assertFalse(
            AppShortcut.isNewChat("org.flipgpt.app.action.new_chat"),
        )
    }
}
