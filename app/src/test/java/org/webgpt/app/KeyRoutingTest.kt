package org.webgpt.app

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Login-popup regression tests (promised Dec 24, 2026).
 *
 * Covered here, on the JVM: D-pad/typing keys target the popup while it
 * is on screen (the reported "focus stays on the page behind the popup"
 * failure), and Back closes the popup without exiting the app.
 *
 * Still device-verified only (Joe's Schok is the gate; no JVM test can
 * prove them): the popup actually attaching/rendering in-app, the
 * sign-in redirect returning to the main page, and session cookies
 * persisting across restart. Those paths live in PopupManager /
 * NavigationPolicy and depend on a real WebView and CookieManager.
 */
class KeyRoutingTest {

    @Test
    fun keysTargetPopupWhileItIsOpen() {
        assertEquals(KeyRouting.Target.POPUP, KeyRouting.target(hasOpenPopup = true))
    }

    @Test
    fun keysTargetMainPageWhenNoPopup() {
        assertEquals(KeyRouting.Target.MAIN, KeyRouting.target(hasOpenPopup = false))
    }

    @Test
    fun backClosesPopupInsteadOfExiting() {
        assertEquals(
            KeyRouting.BackAction.CLOSE_POPUP,
            KeyRouting.backAction(isEditing = false, hasOpenPopup = true, canGoBack = false),
        )
    }

    @Test
    fun backClosesPopupBeforeMainPageHistory() {
        assertEquals(
            KeyRouting.BackAction.CLOSE_POPUP,
            KeyRouting.backAction(isEditing = false, hasOpenPopup = true, canGoBack = true),
        )
    }

    @Test
    fun backPausesTypingBeforeClosingPopup() {
        assertEquals(
            KeyRouting.BackAction.PAUSE_TYPING,
            KeyRouting.backAction(isEditing = true, hasOpenPopup = true, canGoBack = true),
        )
    }

    @Test
    fun backPausesTypingOnMainPageToo() {
        assertEquals(
            KeyRouting.BackAction.PAUSE_TYPING,
            KeyRouting.backAction(isEditing = true, hasOpenPopup = false, canGoBack = false),
        )
    }

    @Test
    fun rightSoftkeyCancelsACancelableDialog() {
        assertEquals(
            KeyRouting.DialogBackAction.CANCEL,
            KeyRouting.dialogBackAction(isCancelable = true),
        )
    }

    @Test
    fun rightSoftkeyCannotBypassANonCancelableDialog() {
        // Welcome, offline-retry and the forced WebView pick are
        // non-cancelable gates; the softkey is consumed, never a dismissal.
        assertEquals(
            KeyRouting.DialogBackAction.CONSUME,
            KeyRouting.dialogBackAction(isCancelable = false),
        )
    }

    @Test
    fun backClosesOpenPageMenuBeforeEverythingElse() {
        // Attach/model/message menu up: Back dismisses it, even while
        // typing or with a popup/history behind it.
        assertEquals(
            KeyRouting.BackAction.CLOSE_MENU,
            KeyRouting.backAction(
                isEditing = true, hasOpenPopup = true, canGoBack = true,
                hasOpenMenu = true,
            ),
        )
        assertEquals(
            KeyRouting.BackAction.CLOSE_MENU,
            KeyRouting.backAction(
                isEditing = false, hasOpenPopup = false, canGoBack = false,
                hasOpenMenu = true,
            ),
        )
    }

    @Test
    fun backPausesTypingInsideAnOpenMenuBeforeClosingIt() {
        // Search-chats box inside its dialog: Back pauses typing so
        // Left/Right can step to a result; it must not close the
        // search and throw the query away. The next Back (no longer
        // editing) closes the menu as before.
        assertEquals(
            KeyRouting.BackAction.PAUSE_TYPING,
            KeyRouting.backAction(
                isEditing = true, hasOpenPopup = false, canGoBack = true,
                hasOpenMenu = true, isEditingInMenu = true,
            ),
        )
        assertEquals(
            KeyRouting.BackAction.CLOSE_MENU,
            KeyRouting.backAction(
                isEditing = false, hasOpenPopup = false, canGoBack = true,
                hasOpenMenu = true, isEditingInMenu = false,
            ),
        )
    }

    @Test
    fun backWithoutOpenMenuKeepsOldOrder() {
        assertEquals(
            KeyRouting.BackAction.PAUSE_TYPING,
            KeyRouting.backAction(
                isEditing = true, hasOpenPopup = false, canGoBack = true,
                hasOpenMenu = false,
            ),
        )
        assertEquals(
            KeyRouting.BackAction.EXIT,
            KeyRouting.backAction(
                isEditing = false, hasOpenPopup = false, canGoBack = false,
                hasOpenMenu = false,
            ),
        )
    }

    @Test
    fun backAsksBeforeLeavingAnUnsentDraft() {
        // Paused draft, no menu/typing/popup: confirm before both
        // history and exit, so the End key cannot throw text away.
        assertEquals(
            KeyRouting.BackAction.CONFIRM_LEAVE_DRAFT,
            KeyRouting.backAction(
                isEditing = false, hasOpenPopup = false, canGoBack = true,
                hasUnsentDraft = true,
            ),
        )
        assertEquals(
            KeyRouting.BackAction.CONFIRM_LEAVE_DRAFT,
            KeyRouting.backAction(
                isEditing = false, hasOpenPopup = false, canGoBack = false,
                hasUnsentDraft = true,
            ),
        )
    }

    @Test
    fun draftConfirmNeverPreemptsMenuTypingOrPopup() {
        // Those Back steps cannot lose the draft, so they keep priority.
        assertEquals(
            KeyRouting.BackAction.CLOSE_MENU,
            KeyRouting.backAction(
                isEditing = false, hasOpenPopup = false, canGoBack = false,
                hasOpenMenu = true, hasUnsentDraft = true,
            ),
        )
        assertEquals(
            KeyRouting.BackAction.PAUSE_TYPING,
            KeyRouting.backAction(
                isEditing = true, hasOpenPopup = false, canGoBack = false,
                hasUnsentDraft = true,
            ),
        )
        assertEquals(
            KeyRouting.BackAction.CLOSE_POPUP,
            KeyRouting.backAction(
                isEditing = false, hasOpenPopup = true, canGoBack = false,
                hasUnsentDraft = true,
            ),
        )
    }

    @Test
    fun backLeavesFullscreenBeforeEverythingElse() {
        // Fullscreen video sits above menu, typing, popup and draft:
        // Back returns to the page, it does not move anything behind.
        assertEquals(
            KeyRouting.BackAction.EXIT_FULLSCREEN,
            KeyRouting.backAction(
                isEditing = true, hasOpenPopup = true, canGoBack = true,
                hasOpenMenu = true, hasUnsentDraft = true,
                isEditingInMenu = true, hasFullscreen = true,
            ),
        )
        assertEquals(
            KeyRouting.BackAction.EXIT_FULLSCREEN,
            KeyRouting.backAction(
                isEditing = false, hasOpenPopup = false, canGoBack = false,
                hasFullscreen = true,
            ),
        )
    }

    @Test
    fun backWalksHistoryThenExits() {
        assertEquals(
            KeyRouting.BackAction.GO_BACK,
            KeyRouting.backAction(isEditing = false, hasOpenPopup = false, canGoBack = true),
        )
        assertEquals(
            KeyRouting.BackAction.EXIT,
            KeyRouting.backAction(isEditing = false, hasOpenPopup = false, canGoBack = false),
        )
    }
}
