package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeWidgetTest {

    @Test
    fun buttonsOpenTheirOwnTargets() {
        assertEquals(
            HomeWidget.Target.NEW_CHAT,
            HomeWidget.targetFor(HomeWidget.BUTTON_NEW_CHAT),
        )
        assertEquals(
            HomeWidget.Target.SETTINGS,
            HomeWidget.targetFor(HomeWidget.BUTTON_SETTINGS),
        )
    }

    @Test
    fun unknownButtonsOpenNothing() {
        assertNull(HomeWidget.targetFor(null))
        assertNull(HomeWidget.targetFor(""))
        assertNull(HomeWidget.targetFor("new-chat"))
        assertNull(HomeWidget.targetFor("NEW_CHAT"))
    }

    @Test
    fun newChatReusesTheShortcutAction() {
        // The widget must land exactly like the launcher
        // shortcut and Quick Settings tile, cold and warm.
        assertEquals(
            AppShortcut.ACTION_NEW_CHAT,
            HomeWidget.actionFor(HomeWidget.Target.NEW_CHAT),
        )
        assertEquals(
            "android.intent.action.APPLICATION_PREFERENCES",
            HomeWidget.actionFor(HomeWidget.Target.SETTINGS),
        )
    }

    @Test
    fun pendingIntentsStayDistinct() {
        assertNotEquals(
            HomeWidget.requestCode(HomeWidget.Target.NEW_CHAT),
            HomeWidget.requestCode(HomeWidget.Target.SETTINGS),
        )
    }

    @Test
    fun immutabilityOnlyWhereTheFlagExists() {
        val updateCurrent = 134217728
        val immutable = 67108864
        assertEquals(updateCurrent, HomeWidget.pendingFlags(21))
        assertEquals(updateCurrent, HomeWidget.pendingFlags(22))
        assertEquals(
            updateCurrent or immutable,
            HomeWidget.pendingFlags(23),
        )
        assertEquals(
            updateCurrent or immutable,
            HomeWidget.pendingFlags(34),
        )
    }
}
