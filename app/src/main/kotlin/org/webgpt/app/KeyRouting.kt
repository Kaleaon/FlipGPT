package org.webgpt.app

/**
 * Pure key-routing decisions for the D-pad layer, split out so they can be
 * regression-tested on the JVM (KeyRoutingTest) without a device.
 *
 * The bug these pin down (Joe, Dec 24, 2026): with the sign-in popup on
 * screen, D-pad focus stayed on the page behind it, because every key
 * action scripted the main WebView. While a popup is up, keys target the
 * popup. Back likewise closes the popup before it can navigate the main
 * page or exit the app, and pauses typing before either.
 */
internal object KeyRouting {

    /** Which WebView a key action scripts. */
    enum class Target { POPUP, MAIN }

    /** What RIGHT softkey / Back does, in priority order. */
    enum class BackAction {
        EXIT_FULLSCREEN, CLOSE_MENU, PAUSE_TYPING, CLOSE_POPUP,
        CONFIRM_LEAVE_DRAFT, GO_BACK, EXIT
    }

    fun target(hasOpenPopup: Boolean): Target =
        if (hasOpenPopup) Target.POPUP else Target.MAIN

    /**
     * An open page menu/popover (attach choices, model list, a message
     * menu) closes first: it is the topmost thing on screen, and Back
     * navigating away or exiting while it is up strands the user mid-task
     * with no keypad way to just dismiss it. One exception: typing in a
     * field inside that menu/modal (the search-chats box and its results)
     * pauses first, so Left/Right can step to a result instead of Back
     * throwing the whole search away; the next Back closes it. Typing
     * behind a menu (composer draft, attach menu up) still closes the
     * menu first and keeps the typing focus. Then typing pauses, then a
     * popup closes (that cannot lose the main page's draft), then an
     * unsent draft asks before Back walks history or exits — on a keypad
     * the End key is Back, so one stray press could otherwise throw a
     * typed message away. History, then exit, come last. A page
     * fullscreen view (video) sits above all of it, so Back leaves
     * fullscreen before anything behind it can move.
     */
    fun backAction(
        isEditing: Boolean,
        hasOpenPopup: Boolean,
        canGoBack: Boolean,
        hasOpenMenu: Boolean = false,
        hasUnsentDraft: Boolean = false,
        isEditingInMenu: Boolean = false,
        hasFullscreen: Boolean = false,
    ): BackAction = when {
        hasFullscreen -> BackAction.EXIT_FULLSCREEN
        isEditingInMenu -> BackAction.PAUSE_TYPING
        hasOpenMenu -> BackAction.CLOSE_MENU
        isEditing -> BackAction.PAUSE_TYPING
        hasOpenPopup -> BackAction.CLOSE_POPUP
        hasUnsentDraft -> BackAction.CONFIRM_LEAVE_DRAFT
        canGoBack -> BackAction.GO_BACK
        else -> BackAction.EXIT
    }

    /** What RIGHT softkey / End / Escape does in a dialog window. */
    enum class DialogBackAction { CANCEL, CONSUME }

    /**
     * Dialog windows do not treat the RIGHT softkey (or End, or Escape)
     * as Back on their own, so every dialog maps them explicitly
     * (Ui.rightSoftkeyIsBack) — Escape is Back on the main screen, so
     * it cannot be a dead key in a dialog. A
     * cancelable dialog cancels, exactly like the Back key, so cancel
     * listeners still run. A non-cancelable dialog (welcome, offline
     * retry, the forced WebView pick) only consumes the key: the softkey
     * must never become a way around a gate Back cannot bypass either.
     */
    fun dialogBackAction(isCancelable: Boolean): DialogBackAction =
        if (isCancelable) DialogBackAction.CANCEL else DialogBackAction.CONSUME
}
