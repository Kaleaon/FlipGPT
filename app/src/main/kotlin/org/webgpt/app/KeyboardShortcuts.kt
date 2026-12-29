package org.webgpt.app

/**
 * The single-key bindings FlipGPT itself handles, for the system
 * keyboard-shortcut helper. Plain Kotlin, so the list can be
 * checked without Android; the key codes mirror KeyEvent.KEYCODE_*.
 *
 * FlipGPT is built for a keypad, so its keys are the whole
 * interface — but nothing told the system what they do. On a
 * device with a hardware keyboard (or a flip whose launcher
 * offers the shortcut helper), asking the system for shortcuts
 * showed only the platform defaults and none of FlipGPT's own:
 * Menu for the menu, Search for find-in-page, Call for voice,
 * the D-pad for scrolling and stepping. This list is exactly
 * the keys KeypadLayer acts on by themselves — no modifier
 * combinations are invented here, because none are bound; the
 * one shifted entry is Shift+Tab stepping the highlight back,
 * which the key layer already honours. While a text field is
 * being edited some of these keys go to the field instead
 * (Home/End move the caret); the labels say what they do on
 * the page, which is where the helper is read from.
 */
internal object KeyboardShortcuts {

    enum class Kind {
        OPEN_MENU,
        BACK,
        FIND_IN_PAGE,
        VOICE,
        FORWARD,
        SCROLL_UP,
        SCROLL_DOWN,
        PREVIOUS_HIGHLIGHT,
        NEXT_HIGHLIGHT,
        ACTIVATE_HIGHLIGHT,
        PAGE_UP,
        PAGE_DOWN,
        JUMP_TO_TOP,
        JUMP_TO_LATEST,
        NEXT_HIGHLIGHT_TAB,
        PREVIOUS_HIGHLIGHT_TAB,
    }

    /** One binding: what it does, the key, and whether Shift rides along. */
    data class Entry(val kind: Kind, val keyCode: Int, val shift: Boolean = false)

    // KeyEvent.KEYCODE_* values, copied so this stays pure.
    private const val KEYCODE_BACK = 4
    private const val KEYCODE_CALL = 5
    private const val KEYCODE_DPAD_UP = 19
    private const val KEYCODE_DPAD_DOWN = 20
    private const val KEYCODE_DPAD_LEFT = 21
    private const val KEYCODE_DPAD_RIGHT = 22
    private const val KEYCODE_DPAD_CENTER = 23
    private const val KEYCODE_TAB = 61
    private const val KEYCODE_MENU = 82
    private const val KEYCODE_SEARCH = 84
    private const val KEYCODE_PAGE_UP = 92
    private const val KEYCODE_PAGE_DOWN = 93
    private const val KEYCODE_MOVE_HOME = 122
    private const val KEYCODE_MOVE_END = 123
    private const val KEYCODE_FORWARD = 125

    /** Every binding, in the order the helper should list them. */
    val entries: List<Entry> = listOf(
        Entry(Kind.OPEN_MENU, KEYCODE_MENU),
        Entry(Kind.BACK, KEYCODE_BACK),
        Entry(Kind.FIND_IN_PAGE, KEYCODE_SEARCH),
        Entry(Kind.VOICE, KEYCODE_CALL),
        Entry(Kind.FORWARD, KEYCODE_FORWARD),
        Entry(Kind.SCROLL_UP, KEYCODE_DPAD_UP),
        Entry(Kind.SCROLL_DOWN, KEYCODE_DPAD_DOWN),
        Entry(Kind.PREVIOUS_HIGHLIGHT, KEYCODE_DPAD_LEFT),
        Entry(Kind.NEXT_HIGHLIGHT, KEYCODE_DPAD_RIGHT),
        Entry(Kind.ACTIVATE_HIGHLIGHT, KEYCODE_DPAD_CENTER),
        Entry(Kind.PAGE_UP, KEYCODE_PAGE_UP),
        Entry(Kind.PAGE_DOWN, KEYCODE_PAGE_DOWN),
        Entry(Kind.JUMP_TO_TOP, KEYCODE_MOVE_HOME),
        Entry(Kind.JUMP_TO_LATEST, KEYCODE_MOVE_END),
        Entry(Kind.NEXT_HIGHLIGHT_TAB, KEYCODE_TAB),
        Entry(Kind.PREVIOUS_HIGHLIGHT_TAB, KEYCODE_TAB, shift = true),
    )
}
