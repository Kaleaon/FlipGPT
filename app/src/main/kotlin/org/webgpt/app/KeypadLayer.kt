package org.webgpt.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.print.PrintAttributes
import android.print.PrintManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.WebStorage
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.EditText
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.WeakHashMap
import org.json.JSONObject
import org.json.JSONTokener

/**
 * D-pad / softkey layer for keypad phones (Schok SC3218: no touchscreen,
 * no long-press). LEFT softkey (or Menu) opens the options menu, RIGHT
 * softkey (or Back, or the End key) goes back, Up/Down scroll the page,
 * Left/Right step a
 * visible highlight through the page's links, buttons and composer, and
 * Center activates the highlighted element. The Call key toggles voice:
 * it clicks the page's voice-mode / dictation control (or its end/stop
 * control when voice is already running).
 *
 * The highlight is a virtual cursor (a CSS class), not real DOM focus:
 * really focusing the composer while stepping would trap Left/Right in
 * caret movement with no way to step away. Center is what turns the
 * highlight into a real focus (composer) or a click (everything else).
 *
 * Single-indicator ownership (Joe, Dec 24, 2026 on-device: orange
 * highlighter and the page's blue focus surround showed together,
 * jamming selection/movement): exactly one indicator is ever visible.
 * The orange virtual cursor owns the screen while stepping; handing
 * off to real DOM focus (typing) removes the orange class so only the
 * page's own focus ring shows, and blurring restores orange on that
 * element. Stepping/scrolling first blurs any stray real focus a click
 * or the page left behind, so a leftover blue ring can never sit on a
 * different element from the orange cursor.
 *
 * While the user is actually editing text (composer/input really focused),
 * D-pad and Center keys are handed back to the WebView untouched, so caret
 * movement and Enter keep their normal meaning. The editing check is a JS
 * round-trip, so a handed-back key lands a beat late; acceptable for v1.
 *
 * Text entry (slice 5): pressing a number key with nothing focused jumps
 * to the composer (or the first sign-in box) and delivers the key there,
 * so typing never goes nowhere. RIGHT/Back while editing pauses typing
 * (blur, draft kept) instead of navigating away; a second press goes back.
 * If the phone's keypad IME sends raw digits into the page instead of
 * letters, Settings can turn on a built-in multi-tap bridge (2=abc, ...,
 * * punctuation, # cycles abc/Abc/ABC/123) that inserts via JS. It is off
 * by default so a working IME is never double-fed. The same bridge feeds
 * the native Find in page box (see MultiTap): that IME would send raw
 * digits there too, so without it Find would be untypeable on exactly
 * the phones the bridge exists for.
 *
 * Popup focus trap (Joe, Dec 24, 2026: D-pad focus stayed on the page
 * behind the sign-in popup): while a popup is on screen every key action
 * scripts the popup WebView, never the main page behind it. The popup
 * also takes Android focus when it attaches and primes a visible
 * highlight on its first field, so stepping starts inside the popup.
 */
internal class KeypadLayer(
    private val activity: MainActivity,
    private val imageActions: ImageActions,
) {

    // Multi-tap state (only used when the Settings toggle is on). The
    // pending character is already inserted in the page; pressing the same
    // key again inside the window replaces it with the next in its cycle.
    // The state machine itself is MultiTap, shared with native text
    // boxes (Find in page) so both surfaces type the same way.
    private val handler = Handler(Looper.getMainLooper())
    private val multiTap = MultiTap.State()

    // Dismiss work for native text boxes, per dialog. A dialog can
    // hold two boxes (the HTTP sign-in prompt); each box registers
    // its own multi-tap hand-back, and setOnDismissListener alone
    // would keep only the last one registered.
    private val dialogDismissWork =
        WeakHashMap<androidx.appcompat.app.AlertDialog, MutableList<() -> Unit>>()
    private val commitPendingRunnable = Runnable { commitPending() }

    // Find-in-page state: the word whose matches are highlighted, and
    // the WebView holding those highlights (popup vs main page differ).
    private var findQuery: String? = null
    private var findView: WebView? = null

    // Held D-pad pacing (see DpadRepeat): when the last scroll/step
    // actually ran, in KeyEvent.eventTime's monotonic clock, plus the
    // last editing state the JS check reported. The cached state is
    // what lets caret repeats through unthrottled while typing; it
    // refreshes on every D-pad/Center check, and a fresh press always
    // runs, so a stale cache can only affect repeats for a beat.
    private var lastScrollRunMs = 0L
    private var lastStepRunMs = 0L
    private var lastKnownEditing = false

    // Menu cursor: the entry last chosen, so the menu reopens there
    // instead of at the top (see MenuCursor). Session-only on purpose:
    // a fresh launch starts at "Type a message" again.
    private var lastMenuIndex = 0

    // Buzz-when-finished watch (see ReplyWatch): polls the page's
    // stop-button state while the activity is in front, so a long
    // answer landing while the phone sits face-up nearby (or while
    // listening with eyes elsewhere) announces itself. Foreground
    // only on purpose: onPause pauses the WebView, so a backgrounded
    // reply is not streaming anyway.
    private var replyWatchState = ReplyWatch.State()
    private var replyWatchRunning = false
    private val replyWatchRunnable = Runnable { pollReplyState() }

    // Read-aloud state: the speech engine is created on first use (its
    // init is async, so a reply asked for before it is ready waits in
    // pendingRead), and speaking tracks whether chunks are queued so
    // the menu item can offer Stop instead of starting over.
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speaking = false
    private var pendingRead: String? = null
    private var lastUtteranceId: String? = null

    // Pause/resume: the engine cannot pause mid-utterance, so a pause
    // stops it and keeps the chunk list plus the chunk being spoken;
    // resume requeues from that chunk. A reading paused before the
    // engine was ready keeps its raw text instead. The generation
    // tags every queued utterance (see ReadAloud.utteranceId) so
    // callbacks flushed by a pause/stop cannot clear a live reading.
    private var pausedReading = false
    private var pausedText: String? = null

    // Audio focus (see ReadingFocus): a reading asks for the
    // sound before speaking, pauses itself when a call or
    // another app takes it, and resumes when it comes back.
    // readingPausedByFocus marks the pauses focus caused, the
    // only ones a later gain may undo; a pause the user asked
    // for abandons focus and stays paused.
    private var readingPausedByFocus = false
    private var readingFocusHeld = false
    private var readingFocusRequest: AudioFocusRequest? = null
    private val readingFocusListener =
        AudioManager.OnAudioFocusChangeListener { change ->
            onReadingFocusChange(change)
        }
    private var speechChunks: List<String> = emptyList()
    private var speechIndex = 0
    private var speechGeneration = 0

    /** @return true if the key was consumed. */
    fun handle(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code in TEXT_KEYS) {
            if (event.action != KeyEvent.ACTION_DOWN) return true
            // Holding a digit must not spray repeats; holding Delete may.
            if (event.repeatCount > 0 && code != KeyEvent.KEYCODE_DEL) return true
            handleTextKey(event)
            return true
        }
        // Headset / media keys drive Read aloud while a reading
        // exists (see MediaKeys): the button a listener already
        // has in hand, instead of opening the menu over the
        // interruption. With no reading they fall through
        // untouched, keeping the phone's own meaning. Key-up is
        // consumed too, so the WebView never sees half a press;
        // repeats are dropped, one press one action.
        if (MediaKeys.isMediaKey(code)) {
            val state = when {
                pausedReading -> MediaKeys.State.PAUSED
                speaking -> MediaKeys.State.SPEAKING
                pendingRead != null -> MediaKeys.State.PENDING
                else -> MediaKeys.State.IDLE
            }
            val mediaAction = MediaKeys.action(code, state)
                ?: return false
            if (event.action == KeyEvent.ACTION_DOWN &&
                event.repeatCount == 0
            ) {
                when (mediaAction) {
                    MediaKeys.Action.PAUSE,
                    MediaKeys.Action.RESUME,
                    MediaKeys.Action.TOGGLE -> pauseOrResumeReading()
                    MediaKeys.Action.STOP -> {
                        stopReading()
                        toast(
                            activity.getString(
                                R.string.keypad_reading_stopped
                            )
                        )
                    }
                    // A reading paused before the voice was ready
                    // holds raw text, no parts to skip between.
                    MediaKeys.Action.SKIP_FORWARD ->
                        if (pausedText != null) {
                            toast(
                                activity.getString(
                                    R.string.keypad_reading_not_started
                                )
                            )
                        } else {
                            skipReadingBy(1)
                        }
                    MediaKeys.Action.SKIP_BACK ->
                        if (pausedText != null) {
                            toast(
                                activity.getString(
                                    R.string.keypad_reading_not_started
                                )
                            )
                        } else {
                            skipReadingBy(-1)
                        }
                    MediaKeys.Action.NONE -> Unit
                }
            }
            return true
        }
        // Volume keys scroll only when opted in (menu or Settings), and never
        // while Read aloud is speaking — then they must stay volume
        // keys, so the voice can be turned up or down. Otherwise
        // they fall through untouched and Android adjusts volume.
        // Unlike D-pad Up/Down they also scroll while typing: they
        // have no caret job, and scrollPage never blurs the field
        // being edited, so a draft can be read back around.
        if (code == KeyEvent.KEYCODE_VOLUME_UP ||
            code == KeyEvent.KEYCODE_VOLUME_DOWN
        ) {
            val readingAloud = speaking || pausedReading || pendingRead != null
            if (!VolumeScroll.shouldScroll(
                    volumeScrollEnabled(),
                    readingAloud,
                )
            ) {
                return false
            }
            if (event.action == KeyEvent.ACTION_DOWN &&
                DpadRepeat.shouldRun(
                    event.repeatCount, event.eventTime, lastScrollRunMs,
                    DpadRepeat.SCROLL_INTERVAL_MS,
                )
            ) {
                lastScrollRunMs = event.eventTime
                commitPending()
                val dir = VolumeScroll.direction(
                    code == KeyEvent.KEYCODE_VOLUME_UP
                )
                eval("scrollPage($dir, ${scrollAmountPercent()})")
            }
            return true
        }
        if (code !in HANDLED_KEYS) return false
        // Consume the matching key-up so the WebView never sees half a press
        // (and Back does not also fire onBackPressed on release).
        if (event.action != KeyEvent.ACTION_DOWN) return true

        when (code) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_MENU -> {
                if (event.repeatCount == 0) {
                    commitPending()
                    showMenu()
                }
            }
            KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ENDCALL, KeyEvent.KEYCODE_ESCAPE -> {
                if (event.repeatCount == 0) backOrStopTyping()
            }
            KeyEvent.KEYCODE_CALL -> {
                if (event.repeatCount == 0) {
                    commitPending()
                    toggleVoice()
                }
            }
            KeyEvent.KEYCODE_FORWARD -> {
                if (event.repeatCount == 0) goForward()
            }
            KeyEvent.KEYCODE_SEARCH -> {
                if (event.repeatCount == 0) {
                    commitPending()
                    showFindDialog()
                }
            }
            KeyEvent.KEYCODE_DPAD_UP -> if (allowDpad(event, scroll = true)) {
                commitPending(); unlessEditing(event) { eval("scrollPage(-1, ${scrollAmountPercent()})") }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (allowDpad(event, scroll = true)) {
                commitPending(); unlessEditing(event) { eval("scrollPage(1, ${scrollAmountPercent()})") }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (allowDpad(event, scroll = false)) {
                commitPending(); unlessEditing(event) { eval("stepFocus(-1)") }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (allowDpad(event, scroll = false)) {
                commitPending(); unlessEditing(event) { eval("stepFocus(1)") }
            }
            // Keyboard navigation keys (hardware keyboards, and the
            // flips that send them) mean what they mean in a desktop
            // browser instead of falling through to the WebView,
            // where Page keys scroll the wrong box and Tab walks
            // invisible DOM focus with no orange cursor. While a
            // text field is focused unlessEditing hands every one
            // back untouched, so Tab still moves between sign-in
            // fields and Home/End still move the caret.
            KeyEvent.KEYCODE_PAGE_UP -> if (allowDpad(event, scroll = true)) {
                commitPending(); unlessEditing(event) { eval("scrollPage(-1, ${scrollAmountPercent()})") }
            }
            KeyEvent.KEYCODE_PAGE_DOWN -> if (allowDpad(event, scroll = true)) {
                commitPending(); unlessEditing(event) { eval("scrollPage(1, ${scrollAmountPercent()})") }
            }
            KeyEvent.KEYCODE_MOVE_HOME -> {
                if (event.repeatCount == 0) {
                    commitPending(); unlessEditing(event) { eval("scrollEdge(-1)") }
                }
            }
            KeyEvent.KEYCODE_MOVE_END -> {
                if (event.repeatCount == 0) {
                    commitPending(); unlessEditing(event) { eval("scrollEdge(1)") }
                }
            }
            KeyEvent.KEYCODE_TAB -> if (allowDpad(event, scroll = false)) {
                commitPending()
                val dir = if (event.isShiftPressed) -1 else 1
                unlessEditing(event) { eval("stepFocus($dir)") }
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (event.repeatCount == 0) {
                    commitPending()
                    unlessEditing(event) { activate() }
                }
            }
        }
        return true
    }

    /**
     * The WebView keys act on: the top popup while one is on screen, else
     * the main page. This is the focus trap; see [KeyRouting].
     */
    private fun targetView(): WebView? =
        when (KeyRouting.target(activity.popups.hasOpenPopup())) {
            KeyRouting.Target.POPUP -> activity.popups.topPopup()
            KeyRouting.Target.MAIN -> activity.webViewOrNull
        } ?: activity.webViewOrNull

    private fun bigHighlightEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_BIG_HIGHLIGHT, false)

    private fun calmMotionEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_CALM_MOTION, false)

    private fun lineSpacing(): Int =
        LineSpacing.sanitize(
            activity.appPrefs.getInt(App.PREF_LINE_SPACING, LineSpacing.DEFAULT)
        )

    private fun underlineLinksEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_UNDERLINE_LINKS, false)

    private fun wrapCodeLinesEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_WRAP_CODE_LINES, false)

    private fun boldMessageTextEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_BOLD_MESSAGE_TEXT, false)

    private fun fitTablesEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_FIT_TABLES, false)

    private fun fitPicturesEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_FIT_PICTURES, false)

    private fun spaceParagraphsEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_SPACE_PARAGRAPHS, false)

    private fun outlineMessagesEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_OUTLINE_MESSAGES, false)

    private fun biggerCodeTextEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_BIGGER_CODE_TEXT, false)

    private fun widenMessagesEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_WIDEN_MESSAGES, false)

    private fun foldLongWordsEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_FOLD_LONG_WORDS, false)

    private fun hidePageHeaderEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_HIDE_PAGE_HEADER, false)

    private fun dimPicturesEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_DIM_PICTURES, false)

    private fun shadeRepliesEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_SHADE_REPLIES, false)

    private fun biggerHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_BIGGER_HEADINGS, false)

    private fun shadeTableHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_SHADE_TABLE_HEADINGS, false)

    private fun stripeTableRowsEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_STRIPE_TABLE_ROWS, false)

    private fun stickyTableHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_STICKY_TABLE_HEADINGS, false)

    private fun tableGridLinesEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_TABLE_GRID_LINES, false)

    private fun padTableCellsEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_PAD_TABLE_CELLS, false)

    private fun stickyTableFirstColumnEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_STICKY_TABLE_FIRST_COLUMN, false
        )

    private fun topAlignTableCellsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_TOP_ALIGN_TABLE_CELLS, false
        )

    private fun boldTableFirstColumnEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_BOLD_TABLE_FIRST_COLUMN, false
        )

    private fun biggerTableTextEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_BIGGER_TABLE_TEXT, false)

    private fun oneLineTableCellsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_ONE_LINE_TABLE_CELLS, false
        )

    private fun tabularTableNumbersEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_TABULAR_TABLE_NUMBERS, false
        )

    private fun leftAlignTableCellsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_LEFT_ALIGN_TABLE_CELLS, false
        )

    private fun roomierTableRowsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_ROOMIER_TABLE_ROWS, false
        )

    private fun spaceListItemsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SPACE_LIST_ITEMS, false
        )

    private fun indentNestedListsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_INDENT_NESTED_LISTS, false
        )

    private fun stripeListItemsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_STRIPE_LIST_ITEMS, false
        )

    private fun biggerListMarkersEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_BIGGER_LIST_MARKERS, false
        )

    private fun ruleBetweenListItemsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_RULE_BETWEEN_LIST_ITEMS, false
        )

    private fun barBesideQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_BAR_BESIDE_QUOTES, false
        )

    private fun shadeQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SHADE_QUOTES, false
        )

    private fun italicQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_ITALIC_QUOTES, false
        )

    private fun biggerQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_BIGGER_QUOTES, false
        )

    private fun spaceAroundQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SPACE_AROUND_QUOTES, false
        )

    private fun boldQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_BOLD_QUOTES, false
        )

    private fun indentQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_INDENT_QUOTES, false
        )

    private fun padInsideQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_PAD_INSIDE_QUOTES, false
        )

    private fun outlineQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_OUTLINE_QUOTES, false
        )

    private fun lineUnderQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_LINE_UNDER_QUOTES, false
        )

    private fun lineAboveQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_LINE_ABOVE_QUOTES, false
        )

    private fun roundCornersQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_ROUND_CORNERS_QUOTES, false
        )

    private fun shadowUnderQuotesEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SHADOW_UNDER_QUOTES, false
        )

    private fun shadeCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SHADE_CODE_BLOCKS, false
        )

    private fun outlineCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_OUTLINE_CODE_BLOCKS, false
        )

    private fun shadowCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SHADOW_CODE_BLOCKS, false
        )

    private fun spaceAroundCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SPACE_AROUND_CODE_BLOCKS, false
        )

    private fun padInsideCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_PAD_INSIDE_CODE_BLOCKS, false
        )

    private fun roundCornersCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_ROUND_CORNERS_CODE_BLOCKS, false
        )

    private fun indentCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_INDENT_CODE_BLOCKS, false
        )

    private fun barBesideCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_BAR_BESIDE_CODE_BLOCKS, false
        )

    private fun lineUnderCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_LINE_UNDER_CODE_BLOCKS, false
        )

    private fun lineAboveCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_LINE_ABOVE_CODE_BLOCKS, false
        )

    private fun rightLineCodeBlocksEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_RIGHT_LINE_CODE_BLOCKS, false
        )

    private fun spaceAboveHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SPACE_ABOVE_HEADINGS, false
        )

    private fun spaceBelowHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SPACE_BELOW_HEADINGS, false
        )

    private fun lineUnderHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_LINE_UNDER_HEADINGS, false
        )

    private fun lineAboveHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_LINE_ABOVE_HEADINGS, false
        )

    private fun barBesideHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_BAR_BESIDE_HEADINGS, false
        )

    private fun rightLineHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_RIGHT_LINE_HEADINGS, false
        )

    private fun outlineHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_OUTLINE_HEADINGS, false
        )

    private fun shadeHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SHADE_HEADINGS, false
        )

    private fun shadowHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SHADOW_HEADINGS, false
        )

    private fun centerHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_CENTER_HEADINGS, false
        )

    private fun underlineHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_UNDERLINE_HEADINGS, false
        )

    private fun uppercaseHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_UPPERCASE_HEADINGS, false
        )

    private fun spaceHeadingLettersEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SPACE_HEADING_LETTERS, false
        )

    private fun italicHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_ITALIC_HEADINGS, false
        )

    private fun boldHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_BOLD_HEADINGS, false
        )

    private fun padInsideHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_PAD_INSIDE_HEADINGS, false
        )

    private fun roundCornersHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_ROUND_CORNERS_HEADINGS, false
        )

    private fun indentHeadingsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_INDENT_HEADINGS, false
        )

    private fun spaceHeadingWordsEnabled(): Boolean =
        activity.appPrefs.getBoolean(
            App.PREF_SPACE_HEADING_WORDS, false
        )

    private fun highlightColor(): HighlightColor.Choice =
        HighlightColor.sanitize(
            activity.appPrefs.getInt(
                App.PREF_HIGHLIGHT_COLOR, HighlightColor.DEFAULT
            )
        )

    private fun highlightColorName(choice: HighlightColor.Choice): String =
        activity.getString(
            when (choice.key) {
                "pink" -> R.string.keypad_highlight_color_pink
                "green" -> R.string.keypad_highlight_color_green
                "purple" -> R.string.keypad_highlight_color_purple
                else -> R.string.keypad_highlight_color_orange
            }
        )

    /**
     * Helper script plus the remembered highlight size, color,
     * calm-motion and line-spacing choices. Appending them to every evaluation is
     * what makes them survive page reloads, SPA navigations and
     * fresh popups: a newly installed helper starts normal, then
     * these lines immediately set it right, and on an
     * already-installed helper they are a cheap style rewrite.
     */
    private fun helperJs(): String =
        HELPER_JS + "\nwindow.__flipgpt.setHighlightStyle(" +
            bigHighlightEnabled() + ", '" + highlightColor().hex + "');" +
            "\nwindow.__flipgpt.setCalmMotion(" + calmMotionEnabled() + ");" +
            "\nwindow.__flipgpt.setLineSpacing(" + lineSpacing() + ");" +
            "\nwindow.__flipgpt.setUnderlineLinks(" +
            underlineLinksEnabled() + ");" +
            "\nwindow.__flipgpt.setWrapCodeLines(" +
            wrapCodeLinesEnabled() + ");" +
            "\nwindow.__flipgpt.setBoldMessageText(" +
            boldMessageTextEnabled() + ");" +
            "\nwindow.__flipgpt.setFitTables(" +
            fitTablesEnabled() + ");" +
            "\nwindow.__flipgpt.setFitPictures(" +
            fitPicturesEnabled() + ");" +
            "\nwindow.__flipgpt.setSpaceParagraphs(" +
            spaceParagraphsEnabled() + ");" +
            "\nwindow.__flipgpt.setOutlineMessages(" +
            outlineMessagesEnabled() + ");" +
            "\nwindow.__flipgpt.setBiggerCodeText(" +
            biggerCodeTextEnabled() + ");" +
            "\nwindow.__flipgpt.setWidenMessages(" +
            widenMessagesEnabled() + ");" +
            "\nwindow.__flipgpt.setFoldLongWords(" +
            foldLongWordsEnabled() + ");" +
            "\nwindow.__flipgpt.setHidePageHeader(" +
            hidePageHeaderEnabled() + ");" +
            "\nwindow.__flipgpt.setDimPictures(" +
            dimPicturesEnabled() + ");" +
            "\nwindow.__flipgpt.setShadeReplies(" +
            shadeRepliesEnabled() + ");" +
            "\nwindow.__flipgpt.setBiggerHeadings(" +
            biggerHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setShadeTableHeadings(" +
            shadeTableHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setStripeTableRows(" +
            stripeTableRowsEnabled() + ");" +
            "\nwindow.__flipgpt.setStickyTableHeadings(" +
            stickyTableHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setTableGridLines(" +
            tableGridLinesEnabled() + ");" +
            "\nwindow.__flipgpt.setPadTableCells(" +
            padTableCellsEnabled() + ");" +
            "\nwindow.__flipgpt.setStickyTableFirstColumn(" +
            stickyTableFirstColumnEnabled() + ");" +
            "\nwindow.__flipgpt.setTopAlignTableCells(" +
            topAlignTableCellsEnabled() + ");" +
            "\nwindow.__flipgpt.setBoldTableFirstColumn(" +
            boldTableFirstColumnEnabled() + ");" +
            "\nwindow.__flipgpt.setBiggerTableText(" +
            biggerTableTextEnabled() + ");" +
            "\nwindow.__flipgpt.setOneLineTableCells(" +
            oneLineTableCellsEnabled() + ");" +
            "\nwindow.__flipgpt.setTabularTableNumbers(" +
            tabularTableNumbersEnabled() + ");" +
            "\nwindow.__flipgpt.setLeftAlignTableCells(" +
            leftAlignTableCellsEnabled() + ");" +
            "\nwindow.__flipgpt.setRoomierTableRows(" +
            roomierTableRowsEnabled() + ");" +
            "\nwindow.__flipgpt.setSpaceListItems(" +
            spaceListItemsEnabled() + ");" +
            "\nwindow.__flipgpt.setIndentNestedLists(" +
            indentNestedListsEnabled() + ");" +
            "\nwindow.__flipgpt.setStripeListItems(" +
            stripeListItemsEnabled() + ");" +
            "\nwindow.__flipgpt.setBiggerListMarkers(" +
            biggerListMarkersEnabled() + ");" +
            "\nwindow.__flipgpt.setRuleBetweenListItems(" +
            ruleBetweenListItemsEnabled() + ");" +
            "\nwindow.__flipgpt.setBarBesideQuotes(" +
            barBesideQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setShadeQuotes(" +
            shadeQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setItalicQuotes(" +
            italicQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setBiggerQuotes(" +
            biggerQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setSpaceAroundQuotes(" +
            spaceAroundQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setBoldQuotes(" +
            boldQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setIndentQuotes(" +
            indentQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setPadInsideQuotes(" +
            padInsideQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setOutlineQuotes(" +
            outlineQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setLineUnderQuotes(" +
            lineUnderQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setLineAboveQuotes(" +
            lineAboveQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setRoundCornersQuotes(" +
            roundCornersQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setShadowUnderQuotes(" +
            shadowUnderQuotesEnabled() + ");" +
            "\nwindow.__flipgpt.setShadeCodeBlocks(" +
            shadeCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setOutlineCodeBlocks(" +
            outlineCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setShadowCodeBlocks(" +
            shadowCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setSpaceAroundCodeBlocks(" +
            spaceAroundCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setPadInsideCodeBlocks(" +
            padInsideCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setRoundCornersCodeBlocks(" +
            roundCornersCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setIndentCodeBlocks(" +
            indentCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setBarBesideCodeBlocks(" +
            barBesideCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setLineUnderCodeBlocks(" +
            lineUnderCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setLineAboveCodeBlocks(" +
            lineAboveCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setRightLineCodeBlocks(" +
            rightLineCodeBlocksEnabled() + ");" +
            "\nwindow.__flipgpt.setSpaceAboveHeadings(" +
            spaceAboveHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setSpaceBelowHeadings(" +
            spaceBelowHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setLineUnderHeadings(" +
            lineUnderHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setLineAboveHeadings(" +
            lineAboveHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setBarBesideHeadings(" +
            barBesideHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setRightLineHeadings(" +
            rightLineHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setOutlineHeadings(" +
            outlineHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setShadeHeadings(" +
            shadeHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setShadowHeadings(" +
            shadowHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setCenterHeadings(" +
            centerHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setUnderlineHeadings(" +
            underlineHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setUppercaseHeadings(" +
            uppercaseHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setSpaceHeadingLetters(" +
            spaceHeadingLettersEnabled() + ");" +
            "\nwindow.__flipgpt.setItalicHeadings(" +
            italicHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setBoldHeadings(" +
            boldHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setPadInsideHeadings(" +
            padInsideHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setRoundCornersHeadings(" +
            roundCornersHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setIndentHeadings(" +
            indentHeadingsEnabled() + ");" +
            "\nwindow.__flipgpt.setSpaceHeadingWords(" +
            spaceHeadingWordsEnabled() + ");"

    /** Highlights the first field/button in a freshly loaded popup. */
    fun primeFocus(view: WebView) {
        view.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.primeFocus();", null)
    }

    /**
     * Runs [action] unless a text field is really focused, in which case the
     * original key event is re-dispatched to the WebView for caret/Enter
     * handling.
     */
    /**
     * Held-key pace gate (see DpadRepeat): a fresh D-pad press always
     * acts, repeats act at a steady pace and early ones are dropped
     * instead of queueing JS round-trips that keep scrolling or
     * stepping after the key is released. While a text field is
     * focused (last reported state) repeats pass untouched, so
     * holding Left/Right still moves the caret at the phone's rate.
     */
    private fun allowDpad(event: KeyEvent, scroll: Boolean): Boolean {
        if (event.repeatCount > 0 && lastKnownEditing) return true
        val interval = if (scroll) {
            DpadRepeat.SCROLL_INTERVAL_MS
        } else {
            DpadRepeat.STEP_INTERVAL_MS
        }
        val last = if (scroll) lastScrollRunMs else lastStepRunMs
        if (!DpadRepeat.shouldRun(
                event.repeatCount, event.eventTime, last, interval
            )
        ) {
            return false
        }
        if (scroll) lastScrollRunMs = event.eventTime
        else lastStepRunMs = event.eventTime
        return true
    }

    private fun unlessEditing(event: KeyEvent, action: () -> Unit) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.isEditing();") { value ->
            lastKnownEditing = value == "true"
            if (value == "true") {
                webView.dispatchKeyEvent(event)
            } else {
                action()
            }
        }
    }

    /**
     * RIGHT/Back, in priority order (see KeyRouting.backAction): close an
     * open page menu/popover first, then pause typing (blur; the draft
     * stays in the page) instead of navigating away from it, then the
     * normal back (popup, history, exit). Without the menu step, opening
     * the attach/model/message menu left no keypad way to dismiss it —
     * Back left the chat. Without the typing step there was no way out of
     * the composer except the menu, and Back could exit mid-draft. A
     * paused (not focused) draft gets its own confirm before history or
     * exit: the End key is Back here, and one stray press must not throw
     * a typed message away.
     */
    private fun backOrStopTyping() {
        val webView = targetView()
        if (webView == null) {
            activity.handleBackKey()
            return
        }
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.backState();") { value ->
            val state = parseJsString(value).orEmpty()
            // backState carries "draft:<chars>" for a paused unsent
            // message (never while editing or behind a page menu).
            val draftLength = DRAFT_STATE.find(state)
                ?.groupValues?.get(1)?.toIntOrNull() ?: 0
            // Exact tokens, not substrings: "menu-editing" (typing in a
            // field inside the open menu/modal, e.g. search chats)
            // contains both other words but means pause typing first.
            val tokens = state.split(",").toSet()
            val action = KeyRouting.backAction(
                isEditing = "editing" in tokens,
                hasOpenPopup = activity.popups.hasOpenPopup(),
                canGoBack = activity.webViewOrNull?.canGoBack() == true,
                hasOpenMenu = "menu" in tokens,
                hasUnsentDraft = draftLength > 0,
                isEditingInMenu = "menu-editing" in tokens,
            )
            executeBack(webView, action, "editing" in tokens, draftLength)
        }
    }

    private fun executeBack(
        webView: WebView,
        action: KeyRouting.BackAction,
        isEditing: Boolean,
        draftLength: Int = 0,
    ) {
        when (action) {
            KeyRouting.BackAction.CLOSE_MENU -> {
                webView.evaluateJavascript(
                    helperJs() + "\nwindow.__flipgpt.dismissOpenMenu();"
                ) { value ->
                    if (parseJsString(value) == "pending") {
                        // The page may close its menu a frame later. Give
                        // it a beat; if it is still up, fall through to the
                        // next Back action instead of trapping the user
                        // behind a menu that ignores Escape.
                        handler.postDelayed({
                            webView.evaluateJavascript(
                                helperJs() + "\nwindow.__flipgpt.hasOpenMenu();"
                            ) { still ->
                                if (still == "true") {
                                    executeBack(
                                        webView,
                                        KeyRouting.backAction(
                                            isEditing = isEditing,
                                            hasOpenPopup =
                                                activity.popups.hasOpenPopup(),
                                            canGoBack =
                                                activity.webViewOrNull
                                                    ?.canGoBack() == true,
                                            // A stubborn menu must not become
                                            // a way past the draft confirm.
                                            hasUnsentDraft = draftLength > 0,
                                        ),
                                        isEditing,
                                        draftLength,
                                    )
                                }
                            }
                        }, MENU_DISMISS_WAIT_MS)
                    }
                }
            }
            KeyRouting.BackAction.PAUSE_TYPING -> {
                commitPending()
                eval("blurEditing()")
                hideKeyboard()
                toast(activity.getString(R.string.keypad_typing_paused))
            }
            KeyRouting.BackAction.CONFIRM_LEAVE_DRAFT ->
                confirmLeaveDraft(draftLength)
            else -> activity.handleBackKey()
        }
    }

    /**
     * Back would walk history or exit with text typed but not sent.
     * Stay is the focused choice and the right softkey also stays, so
     * Center-by-reflex and a second stray Back both keep the draft;
     * leaving takes a deliberate move to "Leave anyway", which hands
     * back to the normal history/exit path.
     */
    private fun confirmLeaveDraft(draftLength: Int) {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_leave_draft_title)
            .setMessage(
                activity.getString(
                    R.string.keypad_leave_draft_body, draftLength
                )
            )
            .setPositiveButton(R.string.keypad_leave_draft_confirm) { _, _ ->
                activity.handleBackKey()
            }
            .setNegativeButton(R.string.keypad_leave_draft_stay, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        dialog.focusNegativeButton()
    }

    private fun multiTapEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_MULTITAP, false)

    /**
     * A number, star, pound or Delete key. If a text box is already focused the key is
     * delivered there (multi-tap bridge or the phone's own IME). If nothing
     * is focused, focus the composer / first sign-in box first, then
     * deliver — typing must never silently go nowhere. Delete on a fresh
     * focus only focuses; it must not eat a character the user has not seen.
     */
    private fun handleTextKey(event: KeyEvent) {
        val webView = targetView() ?: return
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_POUND && multiTapEnabled()) {
            handler.removeCallbacks(commitPendingRunnable)
            val mode = MultiTap.cycleMode(multiTap)
            toast(activity.getString(R.string.keypad_typing_mode, MODE_LABELS[mode]))
            return
        }
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.isEditing();") { value ->
            if (value == "true") {
                deliverTextKey(event)
            } else {
                webView.evaluateJavascript(
                    helperJs() + "\nwindow.__flipgpt.focusFirstEditable();"
                ) { focused ->
                    if (focused == "true") {
                        showKeyboard()
                        if (code != KeyEvent.KEYCODE_DEL) deliverTextKey(event)
                    } else {
                        toast(activity.getString(R.string.keypad_no_text_field))
                    }
                }
            }
        }
    }

    private fun deliverTextKey(event: KeyEvent) {
        if (multiTapEnabled()) {
            feedMultiTap(event.keyCode)
        } else {
            // The phone's own IME / key character map handles the key.
            targetView()?.dispatchKeyEvent(event)
        }
    }

    /** One multi-tap press in the page: cycle, insert, delete, or punctuation. */
    private fun feedMultiTap(code: Int) {
        when (val action = MultiTap.press(
            multiTap, code, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_STAR,
            MULTI_TAP_CYCLES,
        )) {
            is MultiTap.Action.Insert -> insertText(action.text)
            is MultiTap.Action.ReplaceLast ->
                eval("replaceLast(" + JSONObject.quote(action.text) + ")")
            MultiTap.Action.DeleteBackward -> eval("deleteBackward()")
            MultiTap.Action.None -> return
        }
        // Only a pending cycle character needs the commit window; a
        // 123-mode digit or a delete leaves nothing pending.
        handler.removeCallbacks(commitPendingRunnable)
        if (multiTap.pendingKey != -1) {
            handler.postDelayed(commitPendingRunnable, MULTI_TAP_WINDOW_MS)
        }
    }

    private fun insertText(text: String) {
        eval("insertText(" + JSONObject.quote(text) + ")")
    }

    /**
     * The pending character is already in the page; committing just ends
     * the cycle window (and drops Abc back to abc after its one capital).
     */
    private fun commitPending() {
        handler.removeCallbacks(commitPendingRunnable)
        MultiTap.commit(multiTap)
    }

    private fun eval(call: String) {
        targetView()?.evaluateJavascript(helperJs() + "\nwindow.__flipgpt." + call + ";", null)
    }

    /** Main-page-only actions (New chat) never script a popup. */
    private fun evalMain(call: String) {
        activity.webViewOrNull?.evaluateJavascript(helperJs() + "\nwindow.__flipgpt." + call + ";", null)
    }

    /**
     * Center: click the highlighted element, open share/save for a
     * highlighted picture, or focus the composer if nothing is highlighted.
     */
    private fun activate() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.activate();") { value ->
            val result = parseJsString(value)
            when {
                result == "editable" -> showKeyboard()
                result != null && result.startsWith("image:") -> {
                    val src = result.removePrefix("image:")
                    if (src.isNotEmpty()) imageActions.showDialog(src, webView)
                }
            }
        }
    }

    /** Call key: start voice/dictation, or end it if already running. */
    private fun toggleVoice() {
        // The page microphone and the speech voice must not talk over
        // each other; starting voice cuts any reading off first.
        stopReading()
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.toggleVoice();") { value ->
            when (parseJsString(value)) {
                "started" -> toast(activity.getString(R.string.keypad_voice_started))
                "stopped" -> toast(activity.getString(R.string.keypad_voice_stopped))
                else -> toast(activity.getString(R.string.keypad_voice_none))
            }
        }
    }

    /**
     * Dictate into the message box from the menu: the Call key
     * prefers the page's voice-conversation mode, so speaking a
     * draft you can read back, fix and send yourself meant hunting
     * the composer's small microphone button with Left/Right.
     * Presses only the dictation control, never voice mode; while
     * dictation is already listening the same entry stops it.
     * Reading aloud is cut first so the microphone does not hear
     * the phone's own speech voice.
     */
    private fun dictateMessage() {
        stopReading()
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.dictate();") { value ->
            when (parseJsString(value)) {
                "started" -> toast(activity.getString(R.string.keypad_dictate_started))
                "stopped" -> toast(activity.getString(R.string.keypad_dictate_stopped))
                "menu" -> toast(activity.getString(R.string.keypad_dictate_menu_open))
                else -> toast(activity.getString(R.string.keypad_dictate_none))
            }
        }
    }

    /**
     * One menu item for the page's own swapping button: while a reply is
     * generating it stops it, otherwise it sends the typed message. The
     * alternative was stepping Left/Right through every button on the page
     * to reach Send/Stop, and Enter-while-typing depends on the phone IME.
     */
    private fun sendOrStop() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.sendOrStop();") { value ->
            when (parseJsString(value)) {
                "sent" -> toast(activity.getString(R.string.keypad_message_sent))
                "stopped" -> {
                    // The user stopped it themselves; the finish buzz
                    // would only tell them what they just did.
                    replyWatchState = ReplyWatch.suppressNext(
                        replyWatchState, SystemClock.uptimeMillis()
                    )
                    toast(activity.getString(R.string.keypad_reply_stopped))
                }
                else -> toast(activity.getString(R.string.keypad_nothing_to_send))
            }
        }
    }

    /**
     * Ask for a fresh answer from the menu: clicks the page's own
     * regenerate/retry control for the newest reply. Without this,
     * trying again meant stepping the highlight through every button
     * under the reply to find a small retry icon. Refuses while a
     * reply is still generating (stop it first) and never clicks
     * behind an open page menu.
     */
    private fun regenerateReply() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.regenerateReply();") { value ->
            when (parseJsString(value)) {
                "clicked" -> toast(activity.getString(R.string.keypad_regenerate_started))
                "generating" -> toast(activity.getString(R.string.keypad_regenerate_generating))
                "menu" -> toast(activity.getString(R.string.keypad_regenerate_menu_open))
                else -> toast(activity.getString(R.string.keypad_regenerate_none))
            }
        }
    }

    /**
     * Continue a cut-off reply from the menu: clicks the page's own
     * Continue generating control. A long answer that stops mid-way
     * leaves that button below the reply, buried in Left/Right
     * stepping through every link and button in the thread. Refuses
     * while a reply is still generating and never clicks behind an
     * open page menu.
     */
    private fun continueReply() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.continueReply();") { value ->
            when (parseJsString(value)) {
                "clicked" -> toast(activity.getString(R.string.keypad_continue_started))
                "generating" -> toast(activity.getString(R.string.keypad_continue_generating))
                "menu" -> toast(activity.getString(R.string.keypad_continue_menu_open))
                else -> toast(activity.getString(R.string.keypad_continue_none))
            }
        }
    }

    /**
     * Switch between versions of a reply from the menu: after a
     * regenerate or an edit, the page keeps the earlier answers
     * behind a small previous/next switcher under the reply that
     * only shows on hover/tap, so a keypad user could not get back
     * to the version they liked. Acts on the highlighted reply,
     * else the newest; refuses while generating and behind an open
     * page menu, and says so at the first/last version instead of
     * silently doing nothing.
     */
    private fun replyVersion() {
        val items = arrayOf(
            activity.getString(R.string.keypad_version_previous),
            activity.getString(R.string.keypad_version_next),
        )
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_version_title)
            .setItems(items) { _, which ->
                sendReplyVersion(if (which == 0) -1 else 1)
            }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        // Same list manners as the main menu: Up/Down wrap at the
        // ends instead of dead-ending on a two-entry list.
        applyMenuCursor(dialog, items, 0)
    }

    private fun sendReplyVersion(dir: Int) {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.switchReplyVersion(" + dir + ");"
        ) { value ->
            when (parseJsString(value)) {
                "previous" -> toast(
                    activity.getString(R.string.keypad_version_shown_previous)
                )
                "previous-highlighted" -> toast(
                    activity.getString(
                        R.string.keypad_version_shown_previous_highlighted
                    )
                )
                "next" -> toast(
                    activity.getString(R.string.keypad_version_shown_next)
                )
                "next-highlighted" -> toast(
                    activity.getString(
                        R.string.keypad_version_shown_next_highlighted
                    )
                )
                "edge" -> toast(
                    activity.getString(
                        if (dir < 0) R.string.keypad_version_first
                        else R.string.keypad_version_last
                    )
                )
                "generating" -> toast(
                    activity.getString(R.string.keypad_version_generating)
                )
                "menu" -> toast(
                    activity.getString(R.string.keypad_version_menu_open)
                )
                else -> toast(activity.getString(R.string.keypad_version_none))
            }
        }
    }

    /**
     * Rate a reply from the menu: the highlighted reply when the
     * orange cursor is on or inside one (Next/Previous message jump),
     * else the newest reply. The page thumbs-up/down controls only
     * appear on hover/tap, so on a keypad they are effectively
     * unreachable by stepping. A bad rating may open the page's own
     * feedback form; that is a page menu/modal, so Up/Down steps it
     * and the right softkey closes it like any other.
     */
    private fun rateReply() {
        val items = arrayOf(
            activity.getString(R.string.keypad_rate_good),
            activity.getString(R.string.keypad_rate_bad),
        )
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_rate_title)
            .setItems(items) { _, which -> sendRating(which == 0) }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        // Same list manners as the main menu: Up/Down wrap at the
        // ends instead of dead-ending on a two-entry list.
        applyMenuCursor(dialog, items, 0)
    }

    private fun sendRating(good: Boolean) {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.rateReply(" + good + ");"
        ) { value ->
            when (parseJsString(value)) {
                "good" ->
                    toast(activity.getString(R.string.keypad_rated_good))
                "good-highlighted" -> toast(
                    activity.getString(R.string.keypad_rated_good_highlighted)
                )
                "bad" ->
                    toast(activity.getString(R.string.keypad_rated_bad))
                "bad-highlighted" -> toast(
                    activity.getString(R.string.keypad_rated_bad_highlighted)
                )
                "already" ->
                    toast(activity.getString(R.string.keypad_rated_already))
                "generating" ->
                    toast(activity.getString(R.string.keypad_rate_generating))
                "menu" ->
                    toast(activity.getString(R.string.keypad_rate_menu_open))
                else -> toast(activity.getString(R.string.keypad_rate_none))
            }
        }
    }

    /**
     * Edit one of your own sent messages from the menu: the highlighted
     * message when it is yours (Next/Previous message jump), else your
     * newest message. The page edit button only appears on hover/tap, so
     * on a keypad it is effectively unreachable by stepping. Refuses
     * while typing (a draft must never be yanked away), while a reply is
     * generating, and behind an open page menu.
     */
    private fun editMessage() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.editMessage();") { value ->
            when (parseJsString(value)) {
                "opened" -> {
                    toast(activity.getString(R.string.keypad_edit_opened))
                    showKeyboard()
                }
                "generating" -> toast(activity.getString(R.string.keypad_edit_generating))
                "menu" -> toast(activity.getString(R.string.keypad_edit_menu_open))
                "editing" -> toast(activity.getString(R.string.keypad_edit_typing))
                else -> toast(activity.getString(R.string.keypad_edit_none))
            }
        }
    }

    /**
     * Clear the typed text from the menu: the field being edited, else
     * the composer. Deleting a long draft one Delete press at a time is
     * the slowest path on a keypad, and there is no touch select-all.
     * Asks first with the character count (right softkey = Back keeps
     * the draft), and never clears a field behind an open page menu or
     * modal. The helper re-checks the target when the clear lands, so a
     * page change during the confirm cannot clear the wrong box.
     */
    private fun clearTypedText() {
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.draftLength();") { value ->
            val length = value?.trim()?.toIntOrNull() ?: -1
            when {
                length == -2 ->
                    toast(activity.getString(R.string.keypad_clear_menu_open))
                length <= 0 ->
                    toast(activity.getString(R.string.keypad_clear_none))
                else -> {
                    val dialog = MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.keypad_clear_confirm_title)
                        .setMessage(
                            activity.getString(
                                R.string.keypad_clear_confirm_body, length
                            )
                        )
                        .setPositiveButton(R.string.keypad_clear_confirm) { _, _ ->
                            webView.evaluateJavascript(
                                helperJs() + "\nwindow.__flipgpt.clearDraft();"
                            ) { cleared ->
                                val count =
                                    cleared?.trim()?.toIntOrNull() ?: -1
                                when {
                                    count > 0 -> {
                                        showKeyboard()
                                        toast(
                                            activity.getString(
                                                R.string.keypad_cleared, count
                                            )
                                        )
                                    }
                                    count == -2 -> toast(
                                        activity.getString(
                                            R.string.keypad_clear_menu_open
                                        )
                                    )
                                    else -> toast(
                                        activity.getString(
                                            R.string.keypad_clear_none
                                        )
                                    )
                                }
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .create()
                    dialog.rightSoftkeyIsBack()
                    dialog.show()
                    // Cancel starts focused: Center by reflex keeps
                    // the draft; clearing takes a deliberate move.
                    dialog.focusNegativeButton()
                }
            }
        }
    }

    /**
     * Delete the last word from the menu: the word before the caret
     * in the field being edited, else the composer. One mistyped word
     * otherwise costs a Delete press per character — there is no
     * Ctrl+Backspace on a keypad. No confirm: it takes one word, the
     * toast says how much went, and choosing it again takes the word
     * before that. Never deletes behind an open page menu or modal.
     */
    private fun deleteLastWord() {
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.deleteLastWord();"
        ) { value ->
            val count = value?.trim()?.toIntOrNull() ?: -1
            when {
                count > 0 -> {
                    showKeyboard()
                    toast(activity.getString(R.string.keypad_word_deleted, count))
                }
                count == -2 -> toast(
                    activity.getString(R.string.keypad_delete_word_menu_open)
                )
                else -> toast(
                    activity.getString(R.string.keypad_delete_word_none)
                )
            }
        }
    }

    /**
     * Copy typed text from the menu: a draft typed on a keypad is
     * work, and there is no touch select-all to take it out of the
     * box — keeping a copy before clearing it, or pasting it into
     * another chat, was impossible. Copies the field being edited,
     * else the composer, never a field behind an open page menu or
     * modal, and never a password field. The helper answers with a
     * one-line header (ok/menu/password/long/none) so each refusal
     * gets its own toast; an over-long draft is refused whole,
     * never silently truncated.
     */
    private fun copyTypedText() {
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.draftText();"
        ) { value ->
            val raw = parseJsString(value)
            val split = raw?.indexOf('\n') ?: -1
            val header = if (raw != null && split >= 0) {
                raw.substring(0, split)
            } else {
                ""
            }
            when (header) {
                "ok" -> {
                    val text = raw!!.substring(split + 1)
                    if (text.isBlank()) {
                        toast(activity.getString(R.string.keypad_copy_draft_none))
                    } else {
                        val clipboard =
                            activity.getSystemService(Context.CLIPBOARD_SERVICE)
                                as? ClipboardManager
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("FlipGPT draft", text)
                        )
                        toast(
                            activity.getString(
                                R.string.keypad_draft_copied, text.length
                            )
                        )
                    }
                }
                "menu" -> toast(
                    activity.getString(R.string.keypad_copy_draft_menu_open)
                )
                "password" -> toast(
                    activity.getString(R.string.keypad_copy_draft_password)
                )
                "long" -> toast(
                    activity.getString(R.string.keypad_copy_draft_long)
                )
                else -> toast(
                    activity.getString(R.string.keypad_copy_draft_none)
                )
            }
        }
    }


    /**
     * Cut typed text from the menu: moving a draft to another chat
     * meant Copy typed text, reopen the menu, Clear typed text and
     * confirm — three trips with the draft at risk in between, and
     * no Ctrl+X on a keypad. The clipboard is set FIRST from the
     * same draftText read Copy uses (same target rules: field being
     * edited, else composer, never behind an open page menu/modal,
     * never a password, over-long refused whole); only then is the
     * box cleared through clearDraft. If the clear does not land,
     * the toast says the copy is safe and the draft is still there
     * — the text is never held only in the page being emptied.
     */
    private fun cutTypedText() {
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.draftText();"
        ) { value ->
            val raw = parseJsString(value)
            val split = raw?.indexOf('\n') ?: -1
            val header = if (raw != null && split >= 0) {
                raw.substring(0, split)
            } else {
                ""
            }
            when (header) {
                "ok" -> {
                    val text = raw!!.substring(split + 1)
                    if (text.isBlank()) {
                        toast(activity.getString(R.string.keypad_cut_draft_none))
                    } else {
                        val clipboard =
                            activity.getSystemService(Context.CLIPBOARD_SERVICE)
                                as? ClipboardManager
                        if (clipboard == null) {
                            toast(
                                activity.getString(
                                    R.string.keypad_cut_draft_failed
                                )
                            )
                        } else {
                            clipboard.setPrimaryClip(
                                ClipData.newPlainText("FlipGPT draft", text)
                            )
                            webView.evaluateJavascript(
                                helperJs() +
                                    "\nwindow.__flipgpt.clearDraft();"
                            ) { cleared ->
                                val count =
                                    cleared?.trim()?.toIntOrNull() ?: -1
                                if (count > 0) {
                                    showKeyboard()
                                    toast(
                                        activity.getString(
                                            R.string.keypad_draft_cut,
                                            text.length
                                        )
                                    )
                                } else {
                                    toast(
                                        activity.getString(
                                            R.string.keypad_cut_copied_only,
                                            text.length
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                "menu" -> toast(
                    activity.getString(R.string.keypad_cut_draft_menu_open)
                )
                "password" -> toast(
                    activity.getString(R.string.keypad_cut_draft_password)
                )
                "long" -> toast(
                    activity.getString(R.string.keypad_cut_draft_long)
                )
                else -> toast(
                    activity.getString(R.string.keypad_cut_draft_none)
                )
            }
        }
    }

    /**
     * Share typed text from the menu: a draft could be copied, cut,
     * kept, cleared and read aloud, but sending it to someone (or a
     * notes app) meant Copy typed text, leaving FlipGPT, and pasting
     * it in by hand. Same draftText read Copy uses (field being
     * edited, else composer, never behind an open page menu/modal,
     * never a password, over-long refused whole), handed to the
     * share sheet; the draft itself stays in the box, unsent and
     * uncleared, so sharing a half-written message costs nothing.
     */
    private fun shareTypedText() {
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.draftText();"
        ) { value ->
            val raw = parseJsString(value)
            val split = raw?.indexOf('\n') ?: -1
            val header = if (raw != null && split >= 0) {
                raw.substring(0, split)
            } else {
                ""
            }
            when (header) {
                "ok" -> {
                    val text = raw!!.substring(split + 1)
                    if (text.isBlank()) {
                        toast(activity.getString(R.string.keypad_share_draft_none))
                    } else {
                        activity.shareText(text, null)
                    }
                }
                "menu" -> toast(
                    activity.getString(R.string.keypad_share_draft_menu_open)
                )
                "password" -> toast(
                    activity.getString(R.string.keypad_share_draft_password)
                )
                "long" -> toast(
                    activity.getString(R.string.keypad_share_draft_long)
                )
                else -> toast(
                    activity.getString(R.string.keypad_share_draft_none)
                )
            }
        }
    }

    /**
     * Save typed text as a plain-text file in the Download folder:
     * a draft could be copied, cut, shared, kept inside FlipGPT,
     * cleared and read aloud, but keeping a copy on the phone for
     * offline reading or moving off later meant sharing it to
     * another app and saving it there. Same draftText read Copy
     * uses (field being edited, else composer, never behind an
     * open page menu/modal, never a password, over-long refused
     * whole); the draft stays in the box, unsent and uncleared.
     * The filename carries the chat title (never the draft
     * itself) and a timestamp. Only on this explicit menu choice.
     */
    private fun saveTypedText() {
        commitPending()
        val webView = targetView() ?: return
        val title = webView.title
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.draftText();"
        ) { value ->
            val raw = parseJsString(value)
            val split = raw?.indexOf('\n') ?: -1
            val header = if (raw != null && split >= 0) {
                raw.substring(0, split)
            } else {
                ""
            }
            when (header) {
                "ok" -> {
                    val text = raw!!.substring(split + 1)
                    if (text.isBlank()) {
                        toast(activity.getString(R.string.keypad_save_draft_none))
                    } else {
                        val stamp = SimpleDateFormat(
                            "yyyyMMdd-HHmmss", Locale.US
                        ).format(Date())
                        activity.downloads.saveTextFile(
                            ChatSave.draftFileName(title, stamp), text + "\n"
                        )
                    }
                }
                "menu" -> toast(
                    activity.getString(R.string.keypad_save_draft_menu_open)
                )
                "password" -> toast(
                    activity.getString(R.string.keypad_save_draft_password)
                )
                "long" -> toast(
                    activity.getString(R.string.keypad_save_draft_long)
                )
                else -> toast(
                    activity.getString(R.string.keypad_save_draft_none)
                )
            }
        }
    }

    /**
     * Print typed text, or save it as a PDF, through Android's
     * print screen: a draft could be copied, cut, shared, saved
     * as a text file, kept and read aloud, but a paper/PDF copy
     * meant sending the message first and printing the chat.
     * Same draftText read Copy uses (field being edited, else
     * composer, never behind an open page menu/modal, never a
     * password, over-long refused whole); the draft stays in the
     * box, unsent and uncleared. Only on this explicit choice.
     */
    private fun printTypedText() {
        commitPending()
        val webView = targetView() ?: return
        val title = webView.title
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.draftText();"
        ) { value ->
            val raw = parseJsString(value)
            val split = raw?.indexOf('\n') ?: -1
            val header = if (raw != null && split >= 0) {
                raw.substring(0, split)
            } else {
                ""
            }
            when (header) {
                "ok" -> {
                    val text = raw!!.substring(split + 1)
                    if (text.isBlank()) {
                        toast(activity.getString(R.string.keypad_print_draft_none))
                    } else {
                        val printManager = activity.getSystemService(
                            Context.PRINT_SERVICE
                        ) as? PrintManager
                        if (printManager == null) {
                            toast(
                                activity.getString(
                                    R.string.keypad_print_unavailable
                                )
                            )
                        } else {
                            try {
                                val jobName = PrintChat.draftJobName(title)
                                printManager.print(
                                    jobName,
                                    PrintTextAdapter(jobName, text),
                                    PrintAttributes.Builder().build(),
                                )
                            } catch (t: Throwable) {
                                toast(
                                    activity.getString(
                                        R.string.keypad_print_unavailable
                                    )
                                )
                            }
                        }
                    }
                }
                "menu" -> toast(
                    activity.getString(R.string.keypad_print_draft_menu_open)
                )
                "password" -> toast(
                    activity.getString(R.string.keypad_print_draft_password)
                )
                "long" -> toast(
                    activity.getString(R.string.keypad_print_draft_long)
                )
                else -> toast(
                    activity.getString(R.string.keypad_print_draft_none)
                )
            }
        }
    }

    /**
     * Kept draft from the menu: Copy/Cut typed text put a draft on
     * the clipboard, but the next thing copied anywhere replaces it
     * and a reboot clears it — a long keypad draft parked that way
     * is one stray copy from gone. Keep stores it in FlipGPT's own
     * preferences instead, only on this explicit choice (never
     * automatically, never a password box: the same draftText read
     * Copy uses refuses those), Restore puts it back into the
     * message box here or in another chat across relaunches, and
     * Discard deletes it. Replacing a different kept draft and
     * discarding both ask first, starting on Cancel.
     */
    private fun showKeptDraftChoices() {
        val kept = activity.appPrefs.getString(App.PREF_KEPT_DRAFT, null)
        val choices = KeptDraft.choices(kept)
        val items = choices.map { choice ->
            when (choice) {
                KeptDraft.Choice.KEEP ->
                    activity.getString(R.string.keypad_kept_keep)
                KeptDraft.Choice.RESTORE -> activity.getString(
                    R.string.keypad_kept_restore, kept?.length ?: 0
                )
                KeptDraft.Choice.DISCARD -> activity.getString(
                    R.string.keypad_kept_discard, kept?.length ?: 0
                )
            }
        }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_kept_title)
            .setItems(items) { _, which ->
                when (choices[which]) {
                    KeptDraft.Choice.KEEP -> keepCurrentDraft()
                    KeptDraft.Choice.RESTORE -> {
                        val text = activity.appPrefs
                            .getString(App.PREF_KEPT_DRAFT, null)
                        if (text.isNullOrBlank()) {
                            toast(
                                activity.getString(
                                    R.string.keypad_kept_none
                                )
                            )
                        } else {
                            insertPastedText(
                                text, R.string.keypad_kept_restored
                            )
                        }
                    }
                    KeptDraft.Choice.DISCARD -> confirmDiscardKeptDraft()
                }
            }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        // Same list manners as the main menu: Up/Down wrap at the
        // ends instead of dead-ending on a short list.
        applyMenuCursor(dialog, items, 0)
    }

    private fun keepCurrentDraft() {
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.draftText();"
        ) { value ->
            val raw = parseJsString(value)
            val split = raw?.indexOf('\n') ?: -1
            val header = if (raw != null && split >= 0) {
                raw.substring(0, split)
            } else {
                ""
            }
            when (header) {
                "ok" -> {
                    val text = raw!!.substring(split + 1)
                    val kept = activity.appPrefs
                        .getString(App.PREF_KEPT_DRAFT, null)
                    when (KeptDraft.keepAction(text, kept)) {
                        KeptDraft.KeepAction.KEEP -> storeKeptDraft(text)
                        KeptDraft.KeepAction.SAME -> toast(
                            activity.getString(
                                R.string.keypad_kept_same, text.length
                            )
                        )
                        KeptDraft.KeepAction.CONFIRM_OVERWRITE -> {
                            val dialog = MaterialAlertDialogBuilder(activity)
                                .setTitle(R.string.keypad_kept_replace_title)
                                .setMessage(
                                    activity.getString(
                                        R.string.keypad_kept_replace_body,
                                        kept?.length ?: 0,
                                        text.length,
                                    )
                                )
                                .setPositiveButton(
                                    R.string.keypad_kept_replace
                                ) { _, _ -> storeKeptDraft(text) }
                                .setNegativeButton(
                                    android.R.string.cancel, null
                                )
                                .create()
                            dialog.rightSoftkeyIsBack()
                            dialog.show()
                            // Cancel starts focused: Center by reflex
                            // keeps the old kept draft.
                            dialog.focusNegativeButton()
                        }
                        KeptDraft.KeepAction.TOO_LARGE -> toast(
                            activity.getString(
                                R.string.keypad_kept_long
                            )
                        )
                        KeptDraft.KeepAction.EMPTY -> toast(
                            activity.getString(R.string.keypad_kept_empty)
                        )
                    }
                }
                "menu" -> toast(
                    activity.getString(R.string.keypad_kept_menu_open)
                )
                "password" -> toast(
                    activity.getString(R.string.keypad_kept_password)
                )
                "long" -> toast(
                    activity.getString(R.string.keypad_kept_long)
                )
                else -> toast(
                    activity.getString(R.string.keypad_kept_empty)
                )
            }
        }
    }

    private fun storeKeptDraft(text: String) {
        activity.appPrefs.edit()
            .putString(App.PREF_KEPT_DRAFT, text)
            .apply()
        toast(activity.getString(R.string.keypad_kept_saved, text.length))
    }

    private fun confirmDiscardKeptDraft() {
        val kept = activity.appPrefs.getString(App.PREF_KEPT_DRAFT, null)
        if (kept.isNullOrBlank()) {
            toast(activity.getString(R.string.keypad_kept_none))
            return
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_kept_discard_title)
            .setMessage(
                activity.getString(
                    R.string.keypad_kept_discard_body, kept.length
                )
            )
            .setPositiveButton(R.string.keypad_kept_discard_confirm) { _, _ ->
                activity.appPrefs.edit()
                    .remove(App.PREF_KEPT_DRAFT)
                    .apply()
                toast(
                    activity.getString(R.string.keypad_kept_discarded)
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        // Cancel starts focused: Center by reflex keeps the draft.
        dialog.focusNegativeButton()
    }

    /**
     * Undo typing from the menu: a keypad has no Ctrl+Z, so one
     * wrong Clear, Delete last word or paste had no way back. Asks
     * the page editor itself to undo its last edit in the field
     * being edited, else the composer, never behind an open page
     * menu or modal. The helper answers the character count left
     * plus one (so undoing back to an empty box still reads as
     * done), 0 when the editor had nothing to undo, -2 behind a
     * page menu. Choosing it again undoes the edit before that.
     */
    private fun undoTyping() {
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.undoTyping();"
        ) { value ->
            val count = value?.trim()?.toIntOrNull() ?: -1
            when {
                count > 0 -> {
                    showKeyboard()
                    toast(
                        activity.getString(
                            R.string.keypad_undo_done, count - 1
                        )
                    )
                }
                count == -2 -> toast(
                    activity.getString(R.string.keypad_undo_menu_open)
                )
                else -> toast(
                    activity.getString(R.string.keypad_undo_none)
                )
            }
        }
    }

    /**
     * Redo typing from the menu: Undo typing with no way forward
     * meant overshooting it (or undoing a clear that was meant)
     * lost the edit for good; a keypad has no Ctrl+Shift+Z either.
     * Same target rules and answer protocol as undoTyping.
     */
    private fun redoTyping() {
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.redoTyping();"
        ) { value ->
            val count = value?.trim()?.toIntOrNull() ?: -1
            when {
                count > 0 -> {
                    showKeyboard()
                    toast(
                        activity.getString(
                            R.string.keypad_redo_done, count - 1
                        )
                    )
                }
                count == -2 -> toast(
                    activity.getString(R.string.keypad_redo_menu_open)
                )
                else -> toast(
                    activity.getString(R.string.keypad_redo_none)
                )
            }
        }
    }

    /**
     * Start/end of typed text from the menu: fixing the first word
     * of a long draft otherwise costs a Left press per character,
     * and getting back to keep typing costs them all again — there
     * is no Home/End key on a keypad. One entry toggles: anywhere
     * but the very start goes to the start, choosing it again goes
     * to the end. Same target rules as clearTypedText.
     */
    private fun caretEdge() {
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.caretEdge();"
        ) { value ->
            when (parseJsString(value)) {
                "start" -> {
                    showKeyboard()
                    toast(activity.getString(R.string.keypad_caret_start))
                }
                "end" -> {
                    showKeyboard()
                    toast(activity.getString(R.string.keypad_caret_end))
                }
                "menu" -> toast(
                    activity.getString(R.string.keypad_caret_menu_open)
                )
                else -> toast(
                    activity.getString(R.string.keypad_caret_none)
                )
            }
        }
    }

    /**
     * Attach a file or photo from the menu: clicks the page's own
     * attach/upload control, which raises the existing system file
     * chooser (or the page's attach menu, steppable with Left/Right).
     * Without this, attaching meant stepping the highlight through every
     * button on the page to find a small plus/attach icon.
     */
    private fun attachFile() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.attachFile();") { value ->
            when (parseJsString(value)) {
                "opening" -> toast(activity.getString(R.string.keypad_attach_opening))
                else -> toast(activity.getString(R.string.keypad_attach_none))
            }
        }
    }

    /**
     * Remove attachment from the menu: an attached file sits by the
     * message box with a small x button — a touch target a keypad
     * user could only reach by stepping the highlight onto exactly
     * that button. The helper presses only a remove control tied to
     * the composer (labelled for an attachment/file, or inside the
     * composer form), never a chat/message delete elsewhere on the
     * page, and refuses behind an open page menu. One attachment per
     * choice, so removing several is a deliberate repeat.
     */
    private fun removeAttachment() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.removeAttachment();"
        ) { value ->
            when (parseJsString(value)) {
                "removed" -> toast(
                    activity.getString(R.string.keypad_remove_attachment_done)
                )
                "menu" -> toast(
                    activity.getString(R.string.keypad_remove_attachment_menu)
                )
                else -> toast(
                    activity.getString(R.string.keypad_remove_attachment_none)
                )
            }
        }
    }

    /**
     * Chat tools from the menu: the page's tools control by the
     * message box (deep research, create image, canvas and the
     * like, depending on the account) is a small icon a keypad
     * user could only reach by stepping the highlight through
     * every button on the page. The helper presses only a control
     * that says it is the tools menu — never the attach, model or
     * account controls, and never a mention inside a message or
     * the chat list — lands the orange cursor on the first tool
     * once the list opens, and refuses while typing (pausing
     * first keeps the draft), while a reply is generating, and
     * behind an open page menu. Some page layouts fold the tools
     * into the attach menu instead; then this says so and points
     * at Attach file or photo rather than guessing.
     */
    private fun chatTools() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.chatTools();"
        ) { value ->
            when (parseJsString(value)) {
                "opened" -> toast(
                    activity.getString(R.string.keypad_tools_opened)
                )
                "generating" -> toast(
                    activity.getString(R.string.keypad_tools_generating)
                )
                "menu" -> toast(
                    activity.getString(R.string.keypad_tools_menu_open)
                )
                "editing" -> toast(
                    activity.getString(R.string.keypad_tools_typing)
                )
                else -> toast(
                    activity.getString(R.string.keypad_tools_none)
                )
            }
        }
    }

    /**
     * Temporary chat on/off from the menu. The page's own toggle is a
     * small header icon, so turning a one-off private chat on (or back
     * off) meant stepping the highlight through the whole page to find
     * it. The helper presses only that control — never a chat in the
     * list that merely mentions temporary — and refuses while a draft
     * is typed (switching starts a fresh chat and would throw the
     * draft away), while a reply is generating, and behind an open
     * page menu. When the control does not say which way it was set,
     * the toast stays neutral instead of claiming a private chat the
     * page may not have started.
     */
    private fun toggleTemporaryChat() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.toggleTemporaryChat();"
        ) { value ->
            when (parseJsString(value)) {
                "on" -> toast(
                    activity.getString(R.string.keypad_temporary_on)
                )
                "off" -> toast(
                    activity.getString(R.string.keypad_temporary_off)
                )
                "toggled" -> toast(
                    activity.getString(R.string.keypad_temporary_toggled)
                )
                "draft" -> toast(
                    activity.getString(R.string.keypad_temporary_draft)
                )
                "generating" -> toast(
                    activity.getString(R.string.keypad_temporary_generating)
                )
                "menu" -> toast(
                    activity.getString(R.string.keypad_temporary_menu_open)
                )
                else -> toast(
                    activity.getString(R.string.keypad_temporary_none)
                )
            }
        }
    }

    /**
     * Open/close the page's chat-history sidebar from the menu. Previous
     * chats live in that drawer; without this, reaching one meant stepping
     * the highlight through the whole page hoping to land on the small
     * sidebar toggle. Opening also highlights the first chat in the list.
     */
    private fun toggleChatList() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.toggleChatList();") { value ->
            when (parseJsString(value)) {
                "opened" -> toast(activity.getString(R.string.keypad_chat_list_opened))
                "closed" -> toast(activity.getString(R.string.keypad_chat_list_closed))
                else -> toast(activity.getString(R.string.keypad_chat_list_none))
            }
        }
    }

    /**
     * Search previous chats from the menu: presses the page's own
     * search-chats control (or focuses its search box when the sidebar
     * shows one directly) and lands typing focus in the box. Without
     * this, finding an old chat meant opening the drawer and stepping
     * the highlight through every chat in it. Refuses while typing (a
     * draft must never be yanked away) and behind an open page menu;
     * a search dialog already up just gets its box refocused. After
     * typing, the right softkey pauses typing inside the dialog (see
     * KeyRouting) so Left/Right can step to a result and Center opens
     * it; the next right softkey closes the search.
     */
    private fun searchChats() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.searchChats();") { value ->
            when (parseJsString(value)) {
                "opened" -> {
                    toast(activity.getString(R.string.keypad_search_chats_opened))
                    showKeyboard()
                }
                "menu" -> toast(activity.getString(R.string.keypad_search_chats_menu_open))
                "editing" -> toast(activity.getString(R.string.keypad_search_chats_typing))
                else -> toast(activity.getString(R.string.keypad_search_chats_none))
            }
        }
    }

    /**
     * Open the page's model picker from the menu. The switcher is a
     * small header button; without this, changing model meant stepping
     * the highlight through the whole page to reach it, even though
     * the list it opens is already D-pad steppable. Refuses while a
     * reply is generating and never clicks behind an open page menu.
     */
    private fun chooseModel() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.chooseModel();") { value ->
            when (parseJsString(value)) {
                "opened" -> toast(activity.getString(R.string.keypad_model_opened))
                "generating" -> toast(activity.getString(R.string.keypad_model_generating))
                "menu" -> toast(activity.getString(R.string.keypad_model_menu_open))
                else -> toast(activity.getString(R.string.keypad_model_none))
            }
        }
    }

    /**
     * Open this chat's own options (rename, archive, delete, share)
     * from the menu. The page only shows that control on hover/tap —
     * in the header, or beside the current chat in the drawer — so on
     * a keypad a chat could not be renamed or deleted at all. The
     * helper never guesses another chat's options button in the
     * drawer: only the header control, or the one in the current
     * chat's own row, counts. Refuses while typing (rename would yank
     * the draft), while a reply is generating, and behind an open
     * page menu.
     */
    private fun chatOptions() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.chatOptions();") { value ->
            when (parseJsString(value)) {
                "opened" -> toast(activity.getString(R.string.keypad_chat_options_opened))
                "generating" -> toast(
                    activity.getString(R.string.keypad_chat_options_generating)
                )
                "menu" -> toast(
                    activity.getString(R.string.keypad_chat_options_menu_open)
                )
                "editing" -> toast(
                    activity.getString(R.string.keypad_chat_options_typing)
                )
                else -> toast(activity.getString(R.string.keypad_chat_options_none))
            }
        }
    }

    /**
     * Open the options (rename, archive, delete, share) for the chat
     * the orange highlight is sitting on in the drawer or search
     * results. This chat options only ever opens the open chat's
     * menu — deliberately, so it can never guess a neighbour — which
     * left every other chat's hover-only options button unreachable
     * on a keypad: cleaning up old chats meant opening each one
     * first. Here the highlighted row names the chat, and the helper
     * only presses an options button inside that one row. Refuses
     * while typing, while a reply is generating, and behind an open
     * page menu, same as This chat options.
     */
    private fun highlightedChatOptions() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.highlightedChatOptions();"
        ) { value ->
            when (parseJsString(value)) {
                "opened" -> toast(
                    activity.getString(
                        R.string.keypad_highlighted_chat_options_opened
                    )
                )
                "generating" -> toast(
                    activity.getString(
                        R.string.keypad_chat_options_generating
                    )
                )
                "menu" -> toast(
                    activity.getString(
                        R.string.keypad_highlighted_chat_options_menu_open
                    )
                )
                "editing" -> toast(
                    activity.getString(
                        R.string.keypad_highlighted_chat_options_typing
                    )
                )
                "nohighlight" -> toast(
                    activity.getString(
                        R.string.keypad_highlighted_chat_options_nohighlight
                    )
                )
                else -> toast(
                    activity.getString(
                        R.string.keypad_highlighted_chat_options_none
                    )
                )
            }
        }
    }

    /**
     * Open the page's own account/profile menu (its settings,
     * personalization, log out) from the menu — not FlipGPT's
     * Settings entry below. That button lives at the bottom of the
     * chat-history drawer, so reaching it by stepping meant walking
     * the highlight through every chat in the list, and with the
     * drawer closed it is off-canvas entirely; the helper opens the
     * drawer itself first in that case, then presses the profile
     * control and lands the cursor on the first entry. Refuses while
     * typing (account screens would yank the draft), while a reply is
     * generating, and behind an open page menu.
     */
    private fun accountMenu() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.accountMenu();") { value ->
            when (parseJsString(value)) {
                "opened" -> toast(activity.getString(R.string.keypad_account_opened))
                "generating" -> toast(
                    activity.getString(R.string.keypad_account_generating)
                )
                "menu" -> toast(
                    activity.getString(R.string.keypad_account_menu_open)
                )
                "editing" -> toast(
                    activity.getString(R.string.keypad_account_typing)
                )
                else -> toast(activity.getString(R.string.keypad_account_none))
            }
        }
    }

    /**
     * Forward through page history, from the menu or a Forward key.
     * Back is the right softkey, but after going back there was no
     * keypad way forward again except re-navigating from scratch — a
     * touchscreen user just taps the browser forward arrow. Acts on
     * the popup while one is open, same trap as Reload. Refuses while
     * typing so it can never yank a draft away; pausing typing with
     * the right softkey first is the deliberate path, same as Back.
     */
    private fun goForward() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.isEditing();") { value ->
            when {
                value == "true" ->
                    toast(activity.getString(R.string.keypad_forward_typing))
                webView.canGoForward() -> {
                    commitPending()
                    webView.goForward()
                }
                else -> toast(activity.getString(R.string.keypad_no_forward))
            }
        }
    }

    /**
     * Stop a page that is still loading, from the menu. Reload was
     * the only loading control, so a slow chat on a weak connection
     * could only be waited out or reloaded into the same wait — a
     * touchscreen browser puts an x beside the address bar for
     * exactly this. Acts on the popup while one is open, like
     * Reload and Forward. Progress 100 means the page load itself
     * is done (a reply still generating is Send message / Stop
     * reply, not this), so then it says so instead of pretending.
     */
    private fun stopLoadingPage() {
        val webView = targetView() ?: return
        if (webView.progress in 1..99) {
            webView.stopLoading()
            toast(activity.getString(R.string.keypad_stop_loading_done))
        } else {
            toast(activity.getString(R.string.keypad_stop_loading_none))
        }
    }

    /**
     * Jump to the start of the next/previous message in the chat.
     * Up/Down pages part of the screen at a time and the menu could
     * jump to the two ends, but reading a long thread message by
     * message meant paging through every screenful of a long reply
     * to reach the next turn. The helper lands the orange highlight
     * on the whole message and reports its position, so the toast
     * can say where in the thread the jump landed.
     */
    private fun jumpMessage(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpMessage(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val parts = result.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    if (index != null && total != null) {
                        toast(
                            activity.getString(
                                R.string.keypad_message_position, index, total
                            )
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_message_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_message_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_message_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_message_typing))
                else -> toast(activity.getString(R.string.keypad_message_none))
            }
        }
    }

    /**
     * Go straight to a message by its number. Next/Previous message
     * steps one turn at a time, so reaching message 40 of a long
     * chat meant dozens of menu trips; Where am I already reports
     * the number, so typing it back is the direct route. The box
     * takes digits even when multi-tap is on (that bridge would
     * otherwise turn them into letters), Center or Go jumps, and
     * the right softkey backs out. A number past the end lands on
     * the last message and says so, rather than refusing.
     */
    private fun showGoToMessageDialog() {
        val input = EditText(activity).apply {
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_GO
            hint = activity.getString(R.string.keypad_go_message_hint)
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_go_message_title)
            .setView(input)
            .setPositiveButton(R.string.keypad_go_message_go, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        input.requestFocus()
        var submitted = false
        fun submit() {
            if (submitted) return
            val number = MessageJump.parse(input.text?.toString())
            if (number == null) {
                // Keep the box up so the number can be fixed instead
                // of reopening the menu to try again.
                toast(activity.getString(R.string.keypad_go_message_invalid))
                return
            }
            submitted = true
            dialog.dismiss()
            jumpMessageTo(number)
        }
        // The positive button would dismiss before validating, so
        // its click is taken over after show().
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            ?.setOnClickListener { submit() }
        input.setOnEditorActionListener { _, actionId, event ->
            val enterKey = event != null &&
                event.action == KeyEvent.ACTION_DOWN &&
                (event.keyCode == KeyEvent.KEYCODE_ENTER ||
                    event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
            if (actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_DONE || enterKey
            ) {
                submit()
                true
            } else {
                false
            }
        }
        input.setOnKeyListener { _, code, event ->
            when {
                code == KeyEvent.KEYCODE_DPAD_CENTER ||
                    code == KeyEvent.KEYCODE_ENTER ||
                    code == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.action == KeyEvent.ACTION_DOWN &&
                        event.repeatCount == 0
                    ) {
                        submit()
                    }
                    true
                }
                // With multi-tap on, the phone IME sends raw digits
                // and the bridge turns them into letters everywhere
                // else; this box wants the digits themselves.
                multiTapEnabled() &&
                    code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                    if (event.action == KeyEvent.ACTION_DOWN &&
                        event.repeatCount == 0
                    ) {
                        val digit = ('0' + (code - KeyEvent.KEYCODE_0)).toString()
                        val start = minOf(input.selectionStart, input.selectionEnd)
                            .coerceAtLeast(0)
                        val end = maxOf(input.selectionStart, input.selectionEnd)
                            .coerceAtLeast(start)
                        input.text?.replace(start, end, digit)
                        input.setSelection(start + 1)
                    }
                    true
                }
                multiTapEnabled() && code == KeyEvent.KEYCODE_DEL -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val start = minOf(input.selectionStart, input.selectionEnd)
                        val end = maxOf(input.selectionStart, input.selectionEnd)
                        when {
                            start >= 0 && end > start -> {
                                input.text?.delete(start, end)
                                input.setSelection(start)
                            }
                            start > 0 -> {
                                input.text?.delete(start - 1, start)
                                input.setSelection(start - 1)
                            }
                        }
                    }
                    true
                }
                else -> false
            }
        }
        if (!multiTapEnabled()) {
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE)
                as? InputMethodManager
            imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun jumpMessageTo(number: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpMessageTo(" + number + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val parts = result.substringBefore('|').split("/")
            val index = parts.getOrNull(0)?.toIntOrNull()
            val total = parts.getOrNull(1)?.toIntOrNull()
            when {
                index != null && total != null && parts.size == 2 ->
                    toast(
                        activity.getString(
                            if (result.endsWith("|last")) {
                                R.string.keypad_go_message_last
                            } else {
                                R.string.keypad_message_position
                            },
                            index, total,
                        )
                    )
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_message_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_message_typing))
                else -> toast(activity.getString(R.string.keypad_message_none))
            }
        }
    }

    /**
     * Jump to the next/previous heading inside the conversation.
     * Next/Previous message moves turn by turn, but one long reply
     * with sections still meant paging through every screenful to
     * reach the next section. The helper lands the orange highlight
     * on the heading and reports its position and text, so the toast
     * names the section landed on.
     */
    private fun jumpHeading(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpHeading(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val parts = head.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    val title = result.substringAfter('\n', "").trim()
                    if (index != null && total != null) {
                        toast(
                            if (title.isEmpty()) {
                                activity.getString(
                                    R.string.keypad_heading_position,
                                    index, total,
                                )
                            } else {
                                activity.getString(
                                    R.string.keypad_heading_position_title,
                                    index, total, title,
                                )
                            }
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_heading_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_heading_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_heading_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_heading_typing))
                else -> toast(activity.getString(R.string.keypad_heading_none))
            }
        }
    }

    /**
     * Jump to the next/previous code block in the conversation.
     * Copy code block could only take the highlighted message's
     * first block, the one on screen, or the newest — reaching a
     * specific older block meant paging to it first. Landing the
     * orange highlight on the block itself makes Copy code block
     * take exactly that one; the toast names its first line.
     */
    private fun jumpCodeBlock(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpCodeBlock(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val parts = head.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    val title = result.substringAfter('\n', "").trim()
                    if (index != null && total != null) {
                        toast(
                            if (title.isEmpty()) {
                                activity.getString(
                                    R.string.keypad_code_position,
                                    index, total,
                                )
                            } else {
                                activity.getString(
                                    R.string.keypad_code_position_title,
                                    index, total, title,
                                )
                            }
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_code_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_code_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_code_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_code_typing))
                else -> toast(activity.getString(R.string.keypad_code_none))
            }
        }
    }

    /**
     * Jump to the next/previous table in the conversation. Copy
     * table could only take the highlighted message's first table,
     * the one on screen, or the newest — reaching a specific older
     * table meant paging to it first. Landing the orange highlight
     * on the table itself makes Copy table take exactly that one;
     * the toast names its header row.
     */
    private fun jumpTable(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpTable(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val parts = head.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    val title = result.substringAfter('\n', "").trim()
                    if (index != null && total != null) {
                        toast(
                            if (title.isEmpty()) {
                                activity.getString(
                                    R.string.keypad_table_position,
                                    index, total,
                                )
                            } else {
                                activity.getString(
                                    R.string.keypad_table_position_title,
                                    index, total, title,
                                )
                            }
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_table_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_table_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_table_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_table_typing))
                else -> toast(activity.getString(R.string.keypad_table_none))
            }
        }
    }

    /**
     * Jump to the next/previous link in the conversation. Links in
     * a reply are Left/Right stops, but they sit among every button
     * in the thread, and Copy highlighted link needs the orange
     * cursor already on one — reaching a specific citation meant
     * stepping the whole page. Landing on the link itself makes
     * Center open it and Copy highlighted link take exactly that
     * address; the toast names it.
     */
    private fun jumpLink(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpLink(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val parts = head.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    val title = result.substringAfter('\n', "").trim()
                    if (index != null && total != null) {
                        toast(
                            if (title.isEmpty()) {
                                activity.getString(
                                    R.string.keypad_link_position,
                                    index, total,
                                )
                            } else {
                                activity.getString(
                                    R.string.keypad_link_position_title,
                                    index, total, title,
                                )
                            }
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_link_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_link_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_link_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_link_typing))
                else -> toast(activity.getString(R.string.keypad_link_none))
            }
        }
    }

    /**
     * Jump to the next/previous picture in the conversation. Image
     * actions takes the highlighted picture or the largest one on
     * screen, so reaching a specific older picture to share or save
     * meant paging through the thread to it. Landing on the picture
     * itself makes Center (and Image actions) act on exactly that
     * one; the toast names it when the page labels it.
     */
    private fun jumpImage(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpImage(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val parts = head.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    val title = result.substringAfter('\n', "").trim()
                    if (index != null && total != null) {
                        toast(
                            if (title.isEmpty()) {
                                activity.getString(
                                    R.string.keypad_image_position,
                                    index, total,
                                )
                            } else {
                                activity.getString(
                                    R.string.keypad_image_position_title,
                                    index, total, title,
                                )
                            }
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_image_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_image_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_image_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_image_typing))
                else -> toast(activity.getString(R.string.keypad_image_none))
            }
        }
    }

    /**
     * Jump to the next/previous list in the conversation. Lists are
     * how replies lay out steps and options, but reaching a specific
     * older one meant paging through the thread. Landing on the list
     * itself makes Copy list take exactly that one (nested items
     * included, indented); the toast names its first item. Nested
     * lists are part of their parent list, not separate stops.
     */
    private fun jumpList(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpList(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val parts = head.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    val title = result.substringAfter('\n', "").trim()
                    if (index != null && total != null) {
                        toast(
                            if (title.isEmpty()) {
                                activity.getString(
                                    R.string.keypad_list_position,
                                    index, total,
                                )
                            } else {
                                activity.getString(
                                    R.string.keypad_list_position_title,
                                    index, total, title,
                                )
                            }
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_list_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_list_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_list_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_list_typing))
                else -> toast(activity.getString(R.string.keypad_list_none))
            }
        }
    }

    /**
     * Jump to the next/previous quote in the conversation. Quoted
     * passages are where a reply cites its source text, but reaching
     * a specific older one meant paging through the thread. Landing
     * on the quote itself makes Copy quote take exactly that one;
     * the toast names its first words. A quote inside a quote is
     * part of the outer quote, not a separate stop.
     */
    private fun jumpQuote(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpQuote(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val parts = head.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    val title = result.substringAfter('\n', "").trim()
                    if (index != null && total != null) {
                        toast(
                            if (title.isEmpty()) {
                                activity.getString(
                                    R.string.keypad_quote_position,
                                    index, total,
                                )
                            } else {
                                activity.getString(
                                    R.string.keypad_quote_position_title,
                                    index, total, title,
                                )
                            }
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_quote_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_quote_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_quote_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_quote_typing))
                else -> toast(activity.getString(R.string.keypad_quote_none))
            }
        }
    }


    /**
     * Jump to the next/previous paragraph in the conversation.
     * Headings, code, tables, links, images, lists and quotes all
     * had jumps, but plain prose — most of a long reply — could
     * only be paged a screenful at a time. Landing on the
     * paragraph itself highlights exactly that passage; the toast
     * names its first words. Paragraphs inside a list, quote or
     * table belong to those stops, not this one.
     */
    private fun jumpParagraph(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpParagraph(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val parts = head.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    val title = result.substringAfter('\n', "").trim()
                    if (index != null && total != null) {
                        toast(
                            if (title.isEmpty()) {
                                activity.getString(
                                    R.string.keypad_paragraph_position,
                                    index, total,
                                )
                            } else {
                                activity.getString(
                                    R.string.keypad_paragraph_position_title,
                                    index, total, title,
                                )
                            }
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_paragraph_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_paragraph_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_paragraph_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_paragraph_typing))
                else -> toast(activity.getString(R.string.keypad_paragraph_none))
            }
        }
    }


    /**
     * Jump to the next/previous formula in the conversation.
     * Formulas could be copied, shared, saved and read aloud, but
     * reaching a specific older one meant paging through the
     * thread, and those actions need the cursor on the right one.
     * Landing on the formula itself makes them take exactly that
     * one; the toast names its LaTeX source. A MathML element
     * inside a KaTeX block is that same formula, not a second stop.
     */
    private fun jumpFormula(dir: Int) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.jumpFormula(" + dir + ");"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val parts = head.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    val title = result.substringAfter('\n', "").trim()
                    if (index != null && total != null) {
                        toast(
                            if (title.isEmpty()) {
                                activity.getString(
                                    R.string.keypad_formula_position,
                                    index, total,
                                )
                            } else {
                                activity.getString(
                                    R.string.keypad_formula_position_title,
                                    index, total, title,
                                )
                            }
                        )
                    }
                }
                result == "first" ->
                    toast(activity.getString(R.string.keypad_formula_first))
                result == "last" ->
                    toast(activity.getString(R.string.keypad_formula_last))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_formula_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_formula_typing))
                else -> toast(activity.getString(R.string.keypad_formula_none))
            }
        }
    }

    /**
     * Mark the current reading place, or return to it. All the
     * Next/Previous jumps make it easy to leave a spot in a long
     * chat and hard to find it again a screenful at a time. The
     * helper remembers the message at the reading line plus the
     * chat scroller's position for this page only — a reload or
     * another chat never reuses the mark — and returning restores
     * that screenful with the orange highlight on the message.
     */
    private fun markPlace() {
        placeAction("markPlace()", marked = true)
    }

    private fun returnToMarkedPlace() {
        placeAction("returnToMarkedPlace()", marked = false)
    }

    private fun placeAction(call: String, marked: Boolean) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt." + call + ";"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val parts = result.split("/")
            when {
                parts.size == 2 -> {
                    val index = parts[0].toIntOrNull()
                    val total = parts[1].toIntOrNull()
                    if (index != null && total != null) {
                        toast(
                            activity.getString(
                                if (marked) {
                                    R.string.keypad_place_marked
                                } else {
                                    R.string.keypad_place_returned
                                },
                                index, total,
                            )
                        )
                    }
                }
                result == "nomark" ->
                    toast(activity.getString(R.string.keypad_place_no_mark))
                result == "other" ->
                    toast(activity.getString(R.string.keypad_place_other_chat))
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_place_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_place_typing))
                else -> toast(activity.getString(R.string.keypad_place_none))
            }
        }
    }

    /**
     * Orientation in a long chat: after all the Next/Previous jumps
     * it is easy to lose track of where the reading line sits. The
     * helper reports the message there (or the highlighted one while
     * it is on screen), whose turn it is, the section heading above
     * the reading line, and how far through the chat the scroller
     * sits. Read-only: nothing moves, nothing is highlighted.
     */
    private fun whereAmI() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.whereAmI();"
        ) { value ->
            val result = parseJsString(value).orEmpty()
            val head = result.substringBefore('\n')
            val heading = result.substringAfter('\n', "").trim()
            val parts = head.split("|")
            val pos = parts.getOrNull(0)?.split("/")
            val index = pos?.getOrNull(0)?.toIntOrNull()
            val total = pos?.getOrNull(1)?.toIntOrNull()
            when {
                index != null && total != null -> {
                    val who = activity.getString(
                        when (parts.getOrNull(1)) {
                            "user" -> R.string.keypad_where_you
                            "assistant" -> R.string.keypad_where_chatgpt
                            else -> R.string.keypad_where_message
                        }
                    )
                    val percent = parts.getOrNull(2)?.toIntOrNull() ?: -1
                    toast(
                        when {
                            heading.isNotEmpty() && percent >= 0 ->
                                activity.getString(
                                    R.string.keypad_where_full,
                                    who, index, total, heading, percent,
                                )
                            heading.isNotEmpty() ->
                                activity.getString(
                                    R.string.keypad_where_section,
                                    who, index, total, heading,
                                )
                            percent >= 0 ->
                                activity.getString(
                                    R.string.keypad_where_percent,
                                    who, index, total, percent,
                                )
                            else ->
                                activity.getString(
                                    R.string.keypad_where_plain,
                                    who, index, total,
                                )
                        }
                    )
                }
                result == "menu" ->
                    toast(activity.getString(R.string.keypad_where_menu_open))
                result == "editing" ->
                    toast(activity.getString(R.string.keypad_where_typing))
                else -> toast(activity.getString(R.string.keypad_where_none))
            }
        }
    }

    private fun focusComposer() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.focusComposer();") { value ->
            if (value == "true") {
                showKeyboard()
            } else {
                // A sign-in popup has no composer; land on its first field.
                webView.evaluateJavascript(
                    helperJs() + "\nwindow.__flipgpt.focusFirstEditable();"
                ) { focused ->
                    if (focused == "true") showKeyboard()
                    else toast(activity.getString(R.string.keypad_no_composer))
                }
            }
        }
    }

    /**
     * Paste the clipboard into the composer (or the sign-in box) from
     * the menu. There is no long-press paste menu on a keypad phone,
     * yet shared text is copied to the clipboard for pasting and Copy
     * last reply puts a reply there — without this neither could ever
     * get back into the page. Long clipboard text asks first (see
     * [PasteText]); the insert itself is the multi-tap bridge's JS
     * insert, so the page sees ordinary input events.
     */
    private fun pasteFromClipboard() {
        commitPending()
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager
        val text = clipboard?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(activity)
            ?.toString()
        when (PasteText.action(text)) {
            PasteText.Action.EMPTY ->
                toast(activity.getString(R.string.keypad_paste_empty))
            PasteText.Action.TOO_LARGE -> toast(
                activity.getString(
                    R.string.keypad_paste_too_large,
                    text?.length ?: 0,
                )
            )
            PasteText.Action.CONFIRM -> {
                val dialog = MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.keypad_paste_confirm_title)
                    .setMessage(
                        activity.getString(
                            R.string.keypad_paste_confirm_body,
                            text?.length ?: 0,
                        )
                    )
                    .setPositiveButton(R.string.keypad_paste_confirm) { _, _ ->
                        if (text != null) insertPastedText(text, R.string.keypad_pasted)
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .create()
                dialog.rightSoftkeyIsBack()
                dialog.show()
                // Cancel starts focused: Center by reflex pastes
                // nothing; pasting takes a deliberate move.
                dialog.focusNegativeButton()
            }
            PasteText.Action.PASTE -> if (text != null) {
                insertPastedText(text, R.string.keypad_pasted)
            }
        }
    }

    /**
     * Land pasted text where typing would go: the field already being
     * edited, else the composer, else the first field (a sign-in
     * popup, or a modal's field — the helper traps typing there, so
     * paste can never land in the composer behind a modal).
     */
    private fun insertPastedText(
        text: String,
        doneMessageRes: Int,
        starter: Boolean = false,
    ) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.isEditing();") { value ->
            if (value == "true") {
                finishPaste(webView, text, doneMessageRes, starter)
            } else {
                webView.evaluateJavascript(
                    helperJs() + "\nwindow.__flipgpt.focusComposer();"
                ) { focused ->
                    if (focused == "true") {
                        finishPaste(webView, text, doneMessageRes, starter)
                    } else {
                        webView.evaluateJavascript(
                            helperJs() + "\nwindow.__flipgpt.focusFirstEditable();"
                        ) { first ->
                            if (first == "true") finishPaste(webView, text, doneMessageRes, starter)
                            else toast(
                                activity.getString(R.string.keypad_no_text_field)
                            )
                        }
                    }
                }
            }
        }
    }

    private fun finishPaste(
        webView: WebView,
        text: String,
        doneMessageRes: Int,
        starter: Boolean = false,
    ) {
        // A starter phrase goes through insertStarter, which adds a
        // leading space when the draft before the cursor needs one;
        // pasted text lands exactly as copied.
        val fn = if (starter) "insertStarter" else "insertText"
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt." + fn + "(" +
                JSONObject.quote(text) + ");"
        ) { value ->
            if (value == "true") {
                showKeyboard()
                toast(activity.getString(doneMessageRes, text.length))
            } else {
                toast(activity.getString(R.string.keypad_no_text_field))
            }
        }
    }

    /**
     * Insert a ready-made message opener from the menu. Typing the
     * whole opener is dozens of multi-tap presses before the actual
     * question starts; the phrase lands where typing would go (the
     * field being edited, else the composer, never behind a modal),
     * exactly like paste, and typing continues after it.
     */
    private fun showStarterPhrases() {
        commitPending()
        val labels = StarterPhrases.phrases
            .map { StarterPhrases.label(it) }
            .toTypedArray()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_starter_title)
            .setItems(labels) { _, which ->
                insertPastedText(
                    StarterPhrases.phrases[which],
                    R.string.keypad_starter_inserted,
                    starter = true,
                )
            }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        // Same list manners as the main menu: Up/Down wrap at the
        // ends instead of dead-ending on the last phrase.
        applyMenuCursor(dialog, labels, 0)
    }

    /**
     * A new line inside the message. Enter sends on ChatGPT and the
     * multi-tap cycles have no newline character, so without this a
     * keypad draft is one paragraph no matter how long. Lands where
     * typing would go, exactly like paste: the field being edited,
     * else the composer, else the first field (never behind a modal).
     */
    private fun insertLineBreakFromMenu() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.isEditing();") { value ->
            if (value == "true") {
                finishLineBreak(webView)
            } else {
                webView.evaluateJavascript(
                    helperJs() + "\nwindow.__flipgpt.focusComposer();"
                ) { focused ->
                    if (focused == "true") {
                        finishLineBreak(webView)
                    } else {
                        webView.evaluateJavascript(
                            helperJs() + "\nwindow.__flipgpt.focusFirstEditable();"
                        ) { first ->
                            if (first == "true") finishLineBreak(webView)
                            else toast(
                                activity.getString(R.string.keypad_no_text_field)
                            )
                        }
                    }
                }
            }
        }
    }

    private fun finishLineBreak(webView: WebView) {
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.insertLineBreak();"
        ) { value ->
            when (parseJsString(value)) {
                "ok" -> {
                    showKeyboard()
                    toast(activity.getString(R.string.keypad_line_break_added))
                }
                // A one-line box (search, sign-in) cannot take a break;
                // say so instead of silently doing nothing.
                "single" -> toast(
                    activity.getString(R.string.keypad_line_break_single)
                )
                else -> toast(
                    activity.getString(R.string.keypad_no_text_field)
                )
            }
        }
    }

    private fun showKeyboard() {
        val webView = targetView() ?: return
        webView.requestFocus()
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        val webView = targetView() ?: return
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(webView.windowToken, 0)
    }

    private fun showMenu() {
        // Opening the menu at all migrates a legacy (position-based)
        // Recent list to stable keys, even if Recent itself is never
        // opened in this build — see recentActions.
        recentActions()
        val items = menuItems()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_menu_title)
            .setItems(items) { _, which -> runMenuAction(which) }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        applyMenuCursor(dialog, items, lastMenuIndex)
    }

    /**
     * Every menu action listed A-Z. The menu has grown past seventy
     * entries grouped by job, so finding one by name means scrolling
     * the whole list; this is the same actions in alphabetical order
     * (see MenuCursor.alphabeticalOrder), choosing one runs it exactly
     * as from the main menu. The cursor starts on the action chosen
     * last, and the list keeps the main menu's wrap/page-jump manners.
     */
    private fun showMenuAlphabetical() {
        val items = menuItems()
        val order = MenuCursor.alphabeticalOrder(items.toList(), MENU_AZ_INDEX)
        val labels = order.map { items[it] }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_menu_az_title)
            .setItems(labels) { _, which -> runMenuAction(order[which]) }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        applyMenuCursor(
            dialog,
            labels,
            MenuCursor.positionFor(order, items.toList(), lastMenuIndex),
        )
    }

    /**
     * Find a menu action by typing part of its name. The menu is
     * past ninety entries; Recent covers the handful used daily and
     * A-Z covers browsing, but an action used rarely ("copy table",
     * "read code") still means scrolling most of a list. Here a
     * word or two narrows it to the matches (see
     * MenuCursor.searchActions), choosing one runs it exactly as
     * from the main menu. The box is wired like Find in page —
     * Center shows the matches, multi-tap types when it is on —
     * and a search with no matches reopens with the words still in
     * the box, so a mistyped letter is one Delete from fixed
     * instead of starting over.
     */
    private fun showMenuSearch(prefill: String = "") {
        val input = EditText(activity).apply {
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            hint = activity.getString(R.string.keypad_menu_search_hint)
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            setText(prefill)
            setSelection(text.length)
        }
        var submitted = false
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        fun submit() {
            if (submitted) return
            submitted = true
            val query = input.text?.toString().orEmpty()
            dialog.dismiss()
            showMenuSearchResults(query)
        }
        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_menu_search_title)
            .setView(input)
            .setPositiveButton(R.string.keypad_menu_search_show) { _, _ ->
                submit()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        input.requestFocus()
        wireDialogTextBox(input, dialog) { submit() }
    }

    private fun showMenuSearchResults(query: String) {
        val items = menuItems()
        val order = MenuCursor.searchActions(
            items.toList(), query, MENU_SEARCH_INDEX,
        )
        if (order.isEmpty()) {
            toast(
                activity.getString(
                    if (query.isBlank()) {
                        R.string.keypad_menu_search_empty
                    } else {
                        R.string.keypad_menu_search_none
                    },
                    query.trim(),
                )
            )
            showMenuSearch(query)
            return
        }
        val labels = order.map { items[it] }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_menu_search_results_title)
            .setItems(labels) { _, which -> runMenuAction(order[which]) }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        applyMenuCursor(dialog, labels, 0)
    }

    /**
     * The persisted recent-actions list, newest first, as menu
     * positions. Stored by stable action key (MENU_ACTION_KEYS), so
     * inserting a menu entry in a later build cannot remap the list
     * onto different actions; a list an older build stored as raw
     * positions is rewritten as keys the first time it is read.
     */
    private fun recentActions(): List<Int> {
        val stored = activity.appPrefs.getString(App.PREF_RECENT_ACTIONS, null)
        val indices = MenuCursor.parseRecentStored(
            stored,
            MENU_ACTION_KEYS.toList(),
            setOf(MENU_SEARCH_INDEX, MENU_RECENT_INDEX, MENU_AZ_INDEX),
        )
        if (MenuCursor.isLegacyRecent(stored)) {
            activity.appPrefs.edit()
                .putString(
                    App.PREF_RECENT_ACTIONS,
                    MenuCursor.serializeRecent(indices, MENU_ACTION_KEYS.toList()),
                )
                .apply()
        }
        return indices
    }

    /**
     * The actions chosen most recently, newest first. The menu is
     * past seventy entries grouped by job, but day to day only a
     * handful get used; this is that handful in one short list,
     * remembered across launches. Choosing one runs it exactly as
     * from the main menu (and moves it back to the front). With
     * nothing chosen yet there is no list to show, so it says so
     * instead of opening an empty dialog.
     */
    private fun showMenuRecent() {
        val items = menuItems()
        val order = MenuCursor.recentDisplay(items.toList(), recentActions())
        if (order.isEmpty()) {
            toast(activity.getString(R.string.keypad_menu_recent_empty))
            return
        }
        val labels = order.map { items[it] }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_menu_recent_title)
            .setItems(labels) { _, which -> runMenuAction(order[which]) }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        applyMenuCursor(dialog, labels, 0)
    }

    private fun menuItems(): Array<String> {
        return arrayOf(
            activity.getString(R.string.keypad_menu_composer),
            activity.getString(R.string.keypad_menu_paste),
            activity.getString(R.string.keypad_menu_starter),
            activity.getString(R.string.keypad_menu_line_break),
            activity.getString(R.string.keypad_menu_send_stop),
            activity.getString(R.string.keypad_menu_attach),
            activity.getString(R.string.keypad_menu_remove_attachment),
            activity.getString(R.string.keypad_menu_tools),
            activity.getString(R.string.keypad_menu_voice),
            activity.getString(R.string.keypad_menu_dictate),
            activity.getString(R.string.keypad_menu_new_chat),
            activity.getString(R.string.keypad_menu_temporary),
            activity.getString(R.string.keypad_menu_chat_list),
            activity.getString(R.string.keypad_menu_search_chats),
            activity.getString(R.string.keypad_menu_choose_model),
            activity.getString(R.string.keypad_menu_chat_options),
            activity.getString(R.string.keypad_menu_highlighted_chat_options),
            activity.getString(R.string.keypad_menu_account),
            activity.getString(R.string.keypad_menu_latest),
            activity.getString(R.string.keypad_menu_top),
            activity.getString(R.string.keypad_menu_next_message),
            activity.getString(R.string.keypad_menu_previous_message),
            activity.getString(R.string.keypad_menu_go_message),
            activity.getString(R.string.keypad_menu_next_heading),
            activity.getString(R.string.keypad_menu_previous_heading),
            activity.getString(R.string.keypad_menu_next_code),
            activity.getString(R.string.keypad_menu_previous_code),
            activity.getString(R.string.keypad_menu_next_table),
            activity.getString(R.string.keypad_menu_previous_table),
            activity.getString(R.string.keypad_menu_next_link),
            activity.getString(R.string.keypad_menu_previous_link),
            activity.getString(R.string.keypad_menu_next_image),
            activity.getString(R.string.keypad_menu_previous_image),
            activity.getString(R.string.keypad_menu_next_list),
            activity.getString(R.string.keypad_menu_previous_list),
            activity.getString(R.string.keypad_menu_next_quote),
            activity.getString(R.string.keypad_menu_previous_quote),
            activity.getString(R.string.keypad_menu_next_paragraph),
            activity.getString(R.string.keypad_menu_previous_paragraph),
            activity.getString(R.string.keypad_menu_next_formula),
            activity.getString(R.string.keypad_menu_previous_formula),
            activity.getString(R.string.keypad_menu_mark_place),
            activity.getString(R.string.keypad_menu_return_place),
            activity.getString(R.string.keypad_menu_where),
            activity.getString(R.string.keypad_menu_reload),
            activity.getString(R.string.keypad_menu_forward),
            activity.getString(R.string.keypad_menu_stop_loading),
            activity.getString(
                R.string.keypad_menu_text_size,
                TextZoom.sanitize(
                    activity.appPrefs.getInt(App.PREF_TEXT_ZOOM, TextZoom.DEFAULT)
                ),
            ),
            activity.getString(
                R.string.keypad_menu_page_zoom,
                PageZoom.sanitize(
                    activity.appPrefs.getInt(App.PREF_PAGE_ZOOM, PageZoom.DEFAULT)
                ),
            ),
            activity.getString(
                R.string.keypad_menu_scroll_amount,
                scrollAmountPercent(),
            ),
            activity.getString(
                if (volumeScrollEnabled()) {
                    R.string.keypad_menu_volume_scroll_on
                } else {
                    R.string.keypad_menu_volume_scroll_off
                }
            ),
            activity.getString(
                R.string.keypad_menu_reading_speed,
                ReadAloud.sanitizeRatePercent(
                    activity.appPrefs.getInt(
                        App.PREF_READING_SPEED,
                        ReadAloud.DEFAULT_RATE_PERCENT,
                    )
                ),
            ),
            activity.getString(
                R.string.keypad_menu_reading_pitch,
                ReadAloud.sanitizePitchPercent(
                    activity.appPrefs.getInt(
                        App.PREF_READING_PITCH,
                        ReadAloud.DEFAULT_PITCH_PERCENT,
                    )
                ),
            ),
            activity.getString(
                if (activity.keepScreenOnEnabled()) {
                    R.string.keypad_menu_keep_screen_on
                } else {
                    R.string.keypad_menu_keep_screen_off
                }
            ),
            if (activity.screenBrightnessLevel() == ScreenBrightness.DEFAULT) {
                activity.getString(R.string.keypad_menu_brightness_phone)
            } else {
                activity.getString(
                    R.string.keypad_menu_brightness,
                    activity.screenBrightnessLevel(),
                )
            },
            activity.getString(
                if (buzzOnReplyEnabled()) {
                    R.string.keypad_menu_buzz_on
                } else {
                    R.string.keypad_menu_buzz_off
                }
            ),
            activity.getString(
                if (autoReadReplyEnabled()) {
                    R.string.keypad_menu_auto_read_on
                } else {
                    R.string.keypad_menu_auto_read_off
                }
            ),
            activity.getString(
                if (bigHighlightEnabled()) {
                    R.string.keypad_menu_highlight_big
                } else {
                    R.string.keypad_menu_highlight_normal
                }
            ),
            activity.getString(
                R.string.keypad_menu_highlight_color,
                highlightColorName(highlightColor()),
            ),
            activity.getString(
                if (multiTapEnabled()) {
                    R.string.keypad_menu_multitap_on
                } else {
                    R.string.keypad_menu_multitap_off
                }
            ),
            activity.getString(
                if (reopenLastChatEnabled()) {
                    R.string.keypad_menu_reopen_last_on
                } else {
                    R.string.keypad_menu_reopen_last_off
                }
            ),
            activity.getString(
                if (loadingProgressEnabled()) {
                    R.string.keypad_menu_loading_progress_on
                } else {
                    R.string.keypad_menu_loading_progress_off
                }
            ),
            activity.getString(
                if (webViewOptimizeEnabled()) {
                    R.string.keypad_menu_webview_optimize_on
                } else {
                    R.string.keypad_menu_webview_optimize_off
                }
            ),
            activity.getString(
                if (loadImagesEnabled()) {
                    R.string.keypad_menu_load_images_on
                } else {
                    R.string.keypad_menu_load_images_off
                }
            ),
            activity.getString(
                if (mediaAutoplayEnabled()) {
                    R.string.keypad_menu_media_autoplay_on
                } else {
                    R.string.keypad_menu_media_autoplay_off
                }
            ),
            activity.getString(
                if (savedCopiesFirstEnabled()) {
                    R.string.keypad_menu_saved_copies_on
                } else {
                    R.string.keypad_menu_saved_copies_off
                }
            ),
            activity.getString(
                if (desktopSiteEnabled()) {
                    R.string.keypad_menu_desktop_site_on
                } else {
                    R.string.keypad_menu_desktop_site_off
                }
            ),
            activity.getString(
                if (activity.hideStatusBarEnabled()) {
                    R.string.keypad_menu_hide_status_bar_on
                } else {
                    R.string.keypad_menu_hide_status_bar_off
                }
            ),
            activity.getString(
                if (activity.lockUprightEnabled()) {
                    R.string.keypad_menu_lock_upright_on
                } else {
                    R.string.keypad_menu_lock_upright_off
                }
            ),
            activity.getString(
                if (activity.hideScrollBarsEnabled()) {
                    R.string.keypad_menu_hide_scroll_bars_on
                } else {
                    R.string.keypad_menu_hide_scroll_bars_off
                }
            ),
            activity.getString(
                if (calmMotionEnabled()) {
                    R.string.keypad_menu_calm_motion_on
                } else {
                    R.string.keypad_menu_calm_motion_off
                }
            ),
            if (lineSpacing() == LineSpacing.DEFAULT) {
                activity.getString(R.string.keypad_menu_line_spacing_page)
            } else {
                activity.getString(
                    R.string.keypad_menu_line_spacing, lineSpacing()
                )
            },
            activity.getString(
                if (underlineLinksEnabled()) {
                    R.string.keypad_menu_underline_links_on
                } else {
                    R.string.keypad_menu_underline_links_off
                }
            ),
            activity.getString(
                if (wrapCodeLinesEnabled()) {
                    R.string.keypad_menu_wrap_code_on
                } else {
                    R.string.keypad_menu_wrap_code_off
                }
            ),
            activity.getString(
                if (boldMessageTextEnabled()) {
                    R.string.keypad_menu_bold_text_on
                } else {
                    R.string.keypad_menu_bold_text_off
                }
            ),
            activity.getString(
                if (fitTablesEnabled()) {
                    R.string.keypad_menu_fit_tables_on
                } else {
                    R.string.keypad_menu_fit_tables_off
                }
            ),
            activity.getString(
                if (fitPicturesEnabled()) {
                    R.string.keypad_menu_fit_pictures_on
                } else {
                    R.string.keypad_menu_fit_pictures_off
                }
            ),
            activity.getString(
                if (spaceParagraphsEnabled()) {
                    R.string.keypad_menu_space_paragraphs_on
                } else {
                    R.string.keypad_menu_space_paragraphs_off
                }
            ),
            activity.getString(
                if (outlineMessagesEnabled()) {
                    R.string.keypad_menu_outline_messages_on
                } else {
                    R.string.keypad_menu_outline_messages_off
                }
            ),
            activity.getString(
                if (biggerCodeTextEnabled()) {
                    R.string.keypad_menu_bigger_code_on
                } else {
                    R.string.keypad_menu_bigger_code_off
                }
            ),
            activity.getString(
                if (widenMessagesEnabled()) {
                    R.string.keypad_menu_widen_messages_on
                } else {
                    R.string.keypad_menu_widen_messages_off
                }
            ),
            activity.getString(
                if (foldLongWordsEnabled()) {
                    R.string.keypad_menu_fold_words_on
                } else {
                    R.string.keypad_menu_fold_words_off
                }
            ),
            activity.getString(
                if (hidePageHeaderEnabled()) {
                    R.string.keypad_menu_hide_header_on
                } else {
                    R.string.keypad_menu_hide_header_off
                }
            ),
            activity.getString(
                if (dimPicturesEnabled()) {
                    R.string.keypad_menu_dim_pictures_on
                } else {
                    R.string.keypad_menu_dim_pictures_off
                }
            ),
            activity.getString(
                if (shadeRepliesEnabled()) {
                    R.string.keypad_menu_shade_replies_on
                } else {
                    R.string.keypad_menu_shade_replies_off
                }
            ),
            activity.getString(
                if (biggerHeadingsEnabled()) {
                    R.string.keypad_menu_bigger_headings_on
                } else {
                    R.string.keypad_menu_bigger_headings_off
                }
            ),
            activity.getString(
                if (shadeTableHeadingsEnabled()) {
                    R.string.keypad_menu_shade_table_headings_on
                } else {
                    R.string.keypad_menu_shade_table_headings_off
                }
            ),
            activity.getString(
                if (stripeTableRowsEnabled()) {
                    R.string.keypad_menu_stripe_table_rows_on
                } else {
                    R.string.keypad_menu_stripe_table_rows_off
                }
            ),
            activity.getString(
                if (stickyTableHeadingsEnabled()) {
                    R.string.keypad_menu_sticky_table_headings_on
                } else {
                    R.string.keypad_menu_sticky_table_headings_off
                }
            ),
            activity.getString(
                if (tableGridLinesEnabled()) {
                    R.string.keypad_menu_table_grid_lines_on
                } else {
                    R.string.keypad_menu_table_grid_lines_off
                }
            ),
            activity.getString(
                if (padTableCellsEnabled()) {
                    R.string.keypad_menu_pad_table_cells_on
                } else {
                    R.string.keypad_menu_pad_table_cells_off
                }
            ),
            activity.getString(
                if (stickyTableFirstColumnEnabled()) {
                    R.string.keypad_menu_sticky_table_first_column_on
                } else {
                    R.string.keypad_menu_sticky_table_first_column_off
                }
            ),
            activity.getString(
                if (topAlignTableCellsEnabled()) {
                    R.string.keypad_menu_top_align_table_cells_on
                } else {
                    R.string.keypad_menu_top_align_table_cells_off
                }
            ),
            activity.getString(
                if (boldTableFirstColumnEnabled()) {
                    R.string.keypad_menu_bold_table_first_column_on
                } else {
                    R.string.keypad_menu_bold_table_first_column_off
                }
            ),
            activity.getString(
                if (biggerTableTextEnabled()) {
                    R.string.keypad_menu_bigger_table_text_on
                } else {
                    R.string.keypad_menu_bigger_table_text_off
                }
            ),
            activity.getString(
                if (oneLineTableCellsEnabled()) {
                    R.string.keypad_menu_one_line_table_cells_on
                } else {
                    R.string.keypad_menu_one_line_table_cells_off
                }
            ),
            activity.getString(
                if (tabularTableNumbersEnabled()) {
                    R.string.keypad_menu_tabular_table_numbers_on
                } else {
                    R.string.keypad_menu_tabular_table_numbers_off
                }
            ),
            activity.getString(
                if (leftAlignTableCellsEnabled()) {
                    R.string.keypad_menu_left_align_table_cells_on
                } else {
                    R.string.keypad_menu_left_align_table_cells_off
                }
            ),
            activity.getString(
                if (roomierTableRowsEnabled()) {
                    R.string.keypad_menu_roomier_table_rows_on
                } else {
                    R.string.keypad_menu_roomier_table_rows_off
                }
            ),
            activity.getString(
                if (spaceListItemsEnabled()) {
                    R.string.keypad_menu_space_list_items_on
                } else {
                    R.string.keypad_menu_space_list_items_off
                }
            ),
            activity.getString(
                if (indentNestedListsEnabled()) {
                    R.string.keypad_menu_indent_nested_lists_on
                } else {
                    R.string.keypad_menu_indent_nested_lists_off
                }
            ),
            activity.getString(
                if (stripeListItemsEnabled()) {
                    R.string.keypad_menu_stripe_list_items_on
                } else {
                    R.string.keypad_menu_stripe_list_items_off
                }
            ),
            activity.getString(
                if (biggerListMarkersEnabled()) {
                    R.string.keypad_menu_bigger_list_markers_on
                } else {
                    R.string.keypad_menu_bigger_list_markers_off
                }
            ),
            activity.getString(
                if (ruleBetweenListItemsEnabled()) {
                    R.string.keypad_menu_rule_between_list_items_on
                } else {
                    R.string.keypad_menu_rule_between_list_items_off
                }
            ),
            activity.getString(
                if (barBesideQuotesEnabled()) {
                    R.string.keypad_menu_bar_beside_quotes_on
                } else {
                    R.string.keypad_menu_bar_beside_quotes_off
                }
            ),
            activity.getString(
                if (shadeQuotesEnabled()) {
                    R.string.keypad_menu_shade_quotes_on
                } else {
                    R.string.keypad_menu_shade_quotes_off
                }
            ),
            activity.getString(
                if (italicQuotesEnabled()) {
                    R.string.keypad_menu_italic_quotes_on
                } else {
                    R.string.keypad_menu_italic_quotes_off
                }
            ),
            activity.getString(
                if (biggerQuotesEnabled()) {
                    R.string.keypad_menu_bigger_quotes_on
                } else {
                    R.string.keypad_menu_bigger_quotes_off
                }
            ),
            activity.getString(
                if (spaceAroundQuotesEnabled()) {
                    R.string.keypad_menu_space_around_quotes_on
                } else {
                    R.string.keypad_menu_space_around_quotes_off
                }
            ),
            activity.getString(
                if (boldQuotesEnabled()) {
                    R.string.keypad_menu_bold_quotes_on
                } else {
                    R.string.keypad_menu_bold_quotes_off
                }
            ),
            activity.getString(
                if (indentQuotesEnabled()) {
                    R.string.keypad_menu_indent_quotes_on
                } else {
                    R.string.keypad_menu_indent_quotes_off
                }
            ),
            activity.getString(
                if (padInsideQuotesEnabled()) {
                    R.string.keypad_menu_pad_inside_quotes_on
                } else {
                    R.string.keypad_menu_pad_inside_quotes_off
                }
            ),
            activity.getString(
                if (outlineQuotesEnabled()) {
                    R.string.keypad_menu_outline_quotes_on
                } else {
                    R.string.keypad_menu_outline_quotes_off
                }
            ),
            activity.getString(
                if (lineUnderQuotesEnabled()) {
                    R.string.keypad_menu_line_under_quotes_on
                } else {
                    R.string.keypad_menu_line_under_quotes_off
                }
            ),
            activity.getString(
                if (lineAboveQuotesEnabled()) {
                    R.string.keypad_menu_line_above_quotes_on
                } else {
                    R.string.keypad_menu_line_above_quotes_off
                }
            ),
            activity.getString(
                if (roundCornersQuotesEnabled()) {
                    R.string.keypad_menu_round_corners_quotes_on
                } else {
                    R.string.keypad_menu_round_corners_quotes_off
                }
            ),
            activity.getString(
                if (shadowUnderQuotesEnabled()) {
                    R.string.keypad_menu_shadow_under_quotes_on
                } else {
                    R.string.keypad_menu_shadow_under_quotes_off
                }
            ),
            activity.getString(
                if (shadeCodeBlocksEnabled()) {
                    R.string.keypad_menu_shade_code_blocks_on
                } else {
                    R.string.keypad_menu_shade_code_blocks_off
                }
            ),
            activity.getString(
                if (outlineCodeBlocksEnabled()) {
                    R.string.keypad_menu_outline_code_blocks_on
                } else {
                    R.string.keypad_menu_outline_code_blocks_off
                }
            ),
            activity.getString(
                if (shadowCodeBlocksEnabled()) {
                    R.string.keypad_menu_shadow_code_blocks_on
                } else {
                    R.string.keypad_menu_shadow_code_blocks_off
                }
            ),
            activity.getString(
                if (spaceAroundCodeBlocksEnabled()) {
                    R.string.keypad_menu_space_around_code_blocks_on
                } else {
                    R.string.keypad_menu_space_around_code_blocks_off
                }
            ),
            activity.getString(
                if (padInsideCodeBlocksEnabled()) {
                    R.string.keypad_menu_pad_inside_code_blocks_on
                } else {
                    R.string.keypad_menu_pad_inside_code_blocks_off
                }
            ),
            activity.getString(
                if (roundCornersCodeBlocksEnabled()) {
                    R.string.keypad_menu_round_corners_code_blocks_on
                } else {
                    R.string.keypad_menu_round_corners_code_blocks_off
                }
            ),
            activity.getString(
                if (indentCodeBlocksEnabled()) {
                    R.string.keypad_menu_indent_code_blocks_on
                } else {
                    R.string.keypad_menu_indent_code_blocks_off
                }
            ),
            activity.getString(
                if (barBesideCodeBlocksEnabled()) {
                    R.string.keypad_menu_bar_beside_code_blocks_on
                } else {
                    R.string.keypad_menu_bar_beside_code_blocks_off
                }
            ),
            activity.getString(
                if (lineUnderCodeBlocksEnabled()) {
                    R.string.keypad_menu_line_under_code_blocks_on
                } else {
                    R.string.keypad_menu_line_under_code_blocks_off
                }
            ),
            activity.getString(
                if (lineAboveCodeBlocksEnabled()) {
                    R.string.keypad_menu_line_above_code_blocks_on
                } else {
                    R.string.keypad_menu_line_above_code_blocks_off
                }
            ),
            activity.getString(
                if (rightLineCodeBlocksEnabled()) {
                    R.string.keypad_menu_right_line_code_blocks_on
                } else {
                    R.string.keypad_menu_right_line_code_blocks_off
                }
            ),
            activity.getString(
                if (spaceAboveHeadingsEnabled()) {
                    R.string.keypad_menu_space_above_headings_on
                } else {
                    R.string.keypad_menu_space_above_headings_off
                }
            ),
            activity.getString(
                if (spaceBelowHeadingsEnabled()) {
                    R.string.keypad_menu_space_below_headings_on
                } else {
                    R.string.keypad_menu_space_below_headings_off
                }
            ),
            activity.getString(
                if (lineUnderHeadingsEnabled()) {
                    R.string.keypad_menu_line_under_headings_on
                } else {
                    R.string.keypad_menu_line_under_headings_off
                }
            ),
            activity.getString(
                if (lineAboveHeadingsEnabled()) {
                    R.string.keypad_menu_line_above_headings_on
                } else {
                    R.string.keypad_menu_line_above_headings_off
                }
            ),
            activity.getString(
                if (barBesideHeadingsEnabled()) {
                    R.string.keypad_menu_bar_beside_headings_on
                } else {
                    R.string.keypad_menu_bar_beside_headings_off
                }
            ),
            activity.getString(
                if (rightLineHeadingsEnabled()) {
                    R.string.keypad_menu_right_line_headings_on
                } else {
                    R.string.keypad_menu_right_line_headings_off
                }
            ),
            activity.getString(
                if (outlineHeadingsEnabled()) {
                    R.string.keypad_menu_outline_headings_on
                } else {
                    R.string.keypad_menu_outline_headings_off
                }
            ),
            activity.getString(
                if (shadeHeadingsEnabled()) {
                    R.string.keypad_menu_shade_headings_on
                } else {
                    R.string.keypad_menu_shade_headings_off
                }
            ),
            activity.getString(
                if (shadowHeadingsEnabled()) {
                    R.string.keypad_menu_shadow_headings_on
                } else {
                    R.string.keypad_menu_shadow_headings_off
                }
            ),
            activity.getString(
                if (centerHeadingsEnabled()) {
                    R.string.keypad_menu_center_headings_on
                } else {
                    R.string.keypad_menu_center_headings_off
                }
            ),
            activity.getString(
                if (underlineHeadingsEnabled()) {
                    R.string.keypad_menu_underline_headings_on
                } else {
                    R.string.keypad_menu_underline_headings_off
                }
            ),
            activity.getString(
                if (uppercaseHeadingsEnabled()) {
                    R.string.keypad_menu_uppercase_headings_on
                } else {
                    R.string.keypad_menu_uppercase_headings_off
                }
            ),
            activity.getString(
                if (spaceHeadingLettersEnabled()) {
                    R.string.keypad_menu_space_heading_letters_on
                } else {
                    R.string.keypad_menu_space_heading_letters_off
                }
            ),
            activity.getString(
                if (italicHeadingsEnabled()) {
                    R.string.keypad_menu_italic_headings_on
                } else {
                    R.string.keypad_menu_italic_headings_off
                }
            ),
            activity.getString(
                if (boldHeadingsEnabled()) {
                    R.string.keypad_menu_bold_headings_on
                } else {
                    R.string.keypad_menu_bold_headings_off
                }
            ),
            activity.getString(
                if (padInsideHeadingsEnabled()) {
                    R.string.keypad_menu_pad_inside_headings_on
                } else {
                    R.string.keypad_menu_pad_inside_headings_off
                }
            ),
            activity.getString(
                if (roundCornersHeadingsEnabled()) {
                    R.string.keypad_menu_round_corners_headings_on
                } else {
                    R.string.keypad_menu_round_corners_headings_off
                }
            ),
            activity.getString(
                if (indentHeadingsEnabled()) {
                    R.string.keypad_menu_indent_headings_on
                } else {
                    R.string.keypad_menu_indent_headings_off
                }
            ),
            activity.getString(
                if (spaceHeadingWordsEnabled()) {
                    R.string.keypad_menu_space_heading_words_on
                } else {
                    R.string.keypad_menu_space_heading_words_off
                }
            ),
            activity.getString(R.string.keypad_menu_reset_reading_tweaks),
            activity.getString(R.string.keypad_menu_settings),
            activity.getString(R.string.keypad_menu_check_updates),
            activity.getString(R.string.keypad_menu_webview_provider),
            activity.getString(R.string.keypad_menu_restart),
            activity.getString(R.string.keypad_menu_clear_cache),
            activity.getString(R.string.keypad_menu_clear_history),
            activity.getString(R.string.keypad_menu_sign_out),
            activity.getString(R.string.keypad_menu_share),
            activity.getString(R.string.keypad_menu_copy_address),
            activity.getString(R.string.keypad_menu_save_address),
            activity.getString(R.string.keypad_menu_print_address),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_address
                }
            ),
            activity.getString(R.string.keypad_menu_open_address_browser),
            activity.getString(R.string.keypad_menu_open_address),
            activity.getString(R.string.keypad_menu_bookmarks),
            activity.getString(R.string.keypad_bookmark_this),
            activity.getString(R.string.keypad_unbookmark_this),
            activity.getString(R.string.keypad_open_newest_bookmark),
            activity.getString(R.string.keypad_open_oldest_bookmark),
            activity.getString(R.string.keypad_remove_oldest_bookmark),
            activity.getString(R.string.keypad_rename_bookmark_this),
            activity.getString(R.string.keypad_rename_newest_bookmark),
            activity.getString(R.string.keypad_rename_oldest_bookmark),
            activity.getString(R.string.keypad_remove_newest_bookmark),
            activity.getString(R.string.keypad_menu_copy_chat),
            activity.getString(R.string.keypad_menu_share_chat),
            activity.getString(R.string.keypad_menu_save_chat),
            activity.getString(R.string.keypad_menu_save_message),
            activity.getString(R.string.keypad_menu_share_message),
            activity.getString(R.string.keypad_menu_print_message),
            activity.getString(R.string.keypad_menu_print_chat),
            activity.getString(R.string.keypad_menu_open_saved),
            activity.getString(R.string.keypad_menu_share_saved),
            activity.getString(R.string.keypad_menu_copy_reply),
            activity.getString(R.string.keypad_menu_copy_code),
            activity.getString(R.string.keypad_menu_share_code),
            activity.getString(R.string.keypad_menu_save_code),
            activity.getString(R.string.keypad_menu_print_code),
            activity.getString(R.string.keypad_menu_copy_table),
            activity.getString(R.string.keypad_menu_share_table),
            activity.getString(R.string.keypad_menu_save_table),
            activity.getString(R.string.keypad_menu_print_table),
            activity.getString(R.string.keypad_menu_copy_list),
            activity.getString(R.string.keypad_menu_share_list),
            activity.getString(R.string.keypad_menu_save_list),
            activity.getString(R.string.keypad_menu_print_list),
            activity.getString(R.string.keypad_menu_copy_quote),
            activity.getString(R.string.keypad_menu_share_quote),
            activity.getString(R.string.keypad_menu_save_quote),
            activity.getString(R.string.keypad_menu_print_quote),
            activity.getString(R.string.keypad_menu_copy_paragraph),
            activity.getString(R.string.keypad_menu_share_paragraph),
            activity.getString(R.string.keypad_menu_save_paragraph),
            activity.getString(R.string.keypad_menu_print_paragraph),
            activity.getString(R.string.keypad_menu_copy_formula),
            activity.getString(R.string.keypad_menu_share_formula),
            activity.getString(R.string.keypad_menu_save_formula),
            activity.getString(R.string.keypad_menu_print_formula),
            activity.getString(R.string.keypad_menu_copy_section),
            activity.getString(R.string.keypad_menu_share_section),
            activity.getString(R.string.keypad_menu_save_section),
            activity.getString(R.string.keypad_menu_print_section),
            activity.getString(R.string.keypad_menu_copy_heading),
            activity.getString(R.string.keypad_menu_share_heading),
            activity.getString(R.string.keypad_menu_save_heading),
            activity.getString(R.string.keypad_menu_print_heading),
            activity.getString(R.string.keypad_menu_copy_link),
            activity.getString(R.string.keypad_menu_share_link),
            activity.getString(R.string.keypad_menu_save_link),
            activity.getString(R.string.keypad_menu_print_link),
            activity.getString(R.string.keypad_menu_open_link),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_chat
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_reply
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_section
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_list
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_table
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_quote
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_paragraph
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_formula
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_heading
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_code
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_link
                }
            ),
            activity.getString(
                if (speaking || pausedReading || pendingRead != null) {
                    R.string.keypad_menu_stop_reading
                } else {
                    R.string.keypad_menu_read_draft
                }
            ),
            activity.getString(
                if (pausedReading) {
                    R.string.keypad_menu_resume_reading
                } else {
                    R.string.keypad_menu_pause_reading
                }
            ),
            activity.getString(R.string.keypad_menu_skip_reading),
            activity.getString(R.string.keypad_menu_regenerate),
            activity.getString(R.string.keypad_menu_continue),
            activity.getString(R.string.keypad_menu_version),
            activity.getString(R.string.keypad_menu_rate),
            activity.getString(R.string.keypad_menu_edit_message),
            activity.getString(R.string.keypad_menu_clear_draft),
            activity.getString(R.string.keypad_menu_delete_word),
            activity.getString(R.string.keypad_menu_copy_draft),
            activity.getString(R.string.keypad_menu_cut_draft),
            activity.getString(R.string.keypad_menu_share_draft),
            activity.getString(R.string.keypad_menu_save_draft),
            activity.getString(R.string.keypad_menu_print_draft),
            activity.getString(R.string.keypad_menu_kept_draft),
            activity.getString(R.string.keypad_menu_undo),
            activity.getString(R.string.keypad_menu_redo),
            activity.getString(R.string.keypad_menu_caret_edge),
            activity.getString(R.string.keypad_menu_find),
            activity.getString(R.string.keypad_menu_image),
            activity.getString(R.string.keypad_menu_signin),
            activity.getString(R.string.keypad_menu_search),
            activity.getString(R.string.keypad_menu_recent),
            activity.getString(R.string.keypad_menu_az),
            activity.getString(R.string.keypad_menu_help),
        )
    }

    private fun runMenuAction(which: Int) {
        // Recent actions and the A-Z finder are doorways, not
        // actions: they must not become the remembered position
        // (the main menu would reopen on a doorway) nor enter the
        // recent list itself. Every real action is remembered as
        // the menu position and moved to the front of Recent
        // actions, persisted so it survives a relaunch.
        if (which != MENU_SEARCH_INDEX &&
            which != MENU_RECENT_INDEX && which != MENU_AZ_INDEX
        ) {
            lastMenuIndex = which
            val chosenKey = MENU_ACTION_KEYS.getOrNull(which)
            if (chosenKey != null) {
                val recents = MenuCursor.recordRecentKey(
                    recentActions().mapNotNull { MENU_ACTION_KEYS.getOrNull(it) },
                    chosenKey,
                )
                activity.appPrefs.edit()
                    .putString(App.PREF_RECENT_ACTIONS, recents.joinToString(","))
                    .apply()
            }
        }
        when (which) {
            0 -> focusComposer()
            1 -> pasteFromClipboard()
            2 -> showStarterPhrases()
            3 -> insertLineBreakFromMenu()
            4 -> sendOrStop()
            5 -> attachFile()
            6 -> removeAttachment()
            7 -> chatTools()
            8 -> toggleVoice()
            9 -> dictateMessage()
            10 -> evalMain("newChat()")
            11 -> toggleTemporaryChat()
            12 -> toggleChatList()
            13 -> searchChats()
            14 -> chooseModel()
            15 -> chatOptions()
            16 -> highlightedChatOptions()
            17 -> accountMenu()
            // Long threads: Up/Down pages part of a screen at a time, so the
            // ends of a chat need a one-step jump from the menu.
            18 -> eval("scrollEdge(1)")
            19 -> eval("scrollEdge(-1)")
            20 -> jumpMessage(1)
            21 -> jumpMessage(-1)
            22 -> showGoToMessageDialog()
            23 -> jumpHeading(1)
            24 -> jumpHeading(-1)
            25 -> jumpCodeBlock(1)
            26 -> jumpCodeBlock(-1)
            27 -> jumpTable(1)
            28 -> jumpTable(-1)
            29 -> jumpLink(1)
            30 -> jumpLink(-1)
            31 -> jumpImage(1)
            32 -> jumpImage(-1)
            33 -> jumpList(1)
            34 -> jumpList(-1)
            35 -> jumpQuote(1)
            36 -> jumpQuote(-1)
            37 -> jumpParagraph(1)
            38 -> jumpParagraph(-1)
            39 -> jumpFormula(1)
            40 -> jumpFormula(-1)
            41 -> markPlace()
            42 -> returnToMarkedPlace()
            43 -> whereAmI()
            44 -> targetView()?.reload()
            45 -> goForward()
            46 -> stopLoadingPage()
            47 -> cycleTextSize()
            48 -> cyclePageZoom()
            49 -> cycleScrollAmount()
            50 -> toggleVolumeScroll()
            51 -> cycleReadingSpeed()
            52 -> cycleReadingPitch()
            53 -> toggleKeepScreenOn()
            54 -> cycleScreenBrightness()
            55 -> toggleBuzzOnReply()
            56 -> toggleAutoReadReply()
            57 -> toggleBigHighlight()
            58 -> cycleHighlightColor()
            59 -> toggleMultiTap()
            60 -> toggleReopenLastChat()
            61 -> toggleLoadingProgress()
            62 -> toggleWebViewOptimize()
            63 -> toggleLoadImages()
            64 -> toggleMediaAutoplay()
            65 -> toggleSavedCopiesFirst()
            66 -> toggleDesktopSite()
            67 -> toggleHideStatusBar()
            68 -> toggleLockUpright()
            69 -> toggleHideScrollBars()
            70 -> toggleCalmMotion()
            71 -> cycleLineSpacing()
            72 -> toggleUnderlineLinks()
            73 -> toggleWrapCodeLines()
            74 -> toggleBoldMessageText()
            75 -> toggleFitTables()
            76 -> toggleFitPictures()
            77 -> toggleSpaceParagraphs()
            78 -> toggleOutlineMessages()
            79 -> toggleBiggerCodeText()
            80 -> toggleWidenMessages()
            81 -> toggleFoldLongWords()
            82 -> toggleHidePageHeader()
            83 -> toggleDimPictures()
            84 -> toggleShadeReplies()
            85 -> toggleBiggerHeadings()
            86 -> toggleShadeTableHeadings()
            87 -> toggleStripeTableRows()
            88 -> toggleStickyTableHeadings()
            89 -> toggleTableGridLines()
            90 -> togglePadTableCells()
            91 -> toggleStickyTableFirstColumn()
            92 -> toggleTopAlignTableCells()
            93 -> toggleBoldTableFirstColumn()
            94 -> toggleBiggerTableText()
            95 -> toggleOneLineTableCells()
            96 -> toggleTabularTableNumbers()
            97 -> toggleLeftAlignTableCells()
            98 -> toggleRoomierTableRows()
            99 -> toggleSpaceListItems()
            100 -> toggleIndentNestedLists()
            101 -> toggleStripeListItems()
            102 -> toggleBiggerListMarkers()
            103 -> toggleRuleBetweenListItems()
            104 -> toggleBarBesideQuotes()
            105 -> toggleShadeQuotes()
            106 -> toggleItalicQuotes()
            107 -> toggleBiggerQuotes()
            108 -> toggleSpaceAroundQuotes()
            109 -> toggleBoldQuotes()
            110 -> toggleIndentQuotes()
            111 -> togglePadInsideQuotes()
            112 -> toggleOutlineQuotes()
            113 -> toggleLineUnderQuotes()
            114 -> toggleLineAboveQuotes()
            115 -> toggleRoundCornersQuotes()
            116 -> toggleShadowUnderQuotes()
            117 -> toggleShadeCodeBlocks()
            118 -> toggleOutlineCodeBlocks()
            119 -> toggleShadowCodeBlocks()
            120 -> toggleSpaceAroundCodeBlocks()
            121 -> togglePadInsideCodeBlocks()
            122 -> toggleRoundCornersCodeBlocks()
            123 -> toggleIndentCodeBlocks()
            124 -> toggleBarBesideCodeBlocks()
            125 -> toggleLineUnderCodeBlocks()
            126 -> toggleLineAboveCodeBlocks()
            127 -> toggleRightLineCodeBlocks()
            128 -> toggleSpaceAboveHeadings()
            129 -> toggleSpaceBelowHeadings()
            130 -> toggleLineUnderHeadings()
            131 -> toggleLineAboveHeadings()
            132 -> toggleBarBesideHeadings()
            133 -> toggleRightLineHeadings()
            134 -> toggleOutlineHeadings()
            135 -> toggleShadeHeadings()
            136 -> toggleShadowHeadings()
            137 -> toggleCenterHeadings()
            138 -> toggleUnderlineHeadings()
            139 -> toggleUppercaseHeadings()
            140 -> toggleSpaceHeadingLetters()
            141 -> toggleItalicHeadings()
            142 -> toggleBoldHeadings()
            143 -> togglePadInsideHeadings()
            144 -> toggleRoundCornersHeadings()
            145 -> toggleIndentHeadings()
            146 -> toggleSpaceHeadingWords()
            147 -> confirmResetReadingTweaks()
            148 -> activity.startActivity(Intent(activity, SettingsActivity::class.java))
            // Update check lives in Settings (its dialogs and
            // install flow are already D-pad handled there), but
            // reaching it meant opening Settings and stepping
            // down to the button; this entry lands there with
            // the check already running.
            149 -> activity.startActivity(
                Intent(activity, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_CHECK_UPDATES, true)
            )
            // Same doorway for the WebView provider picker: it
            // lived only behind the first Settings button, yet
            // swapping provider is the fix when sign-in or the
            // page itself breaks on the phone's built-in WebView.
            150 -> activity.startActivity(
                Intent(activity, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_WEBVIEW_MANAGER, true)
            )
            // Apply & restart lived only at the bottom of
            // Settings, yet restarting is how the Optimize
            // WebView toggle (just above Settings in this menu)
            // takes effect; this entry asks first, then restarts
            // the same way that button does.
            151 -> confirmRestart()
            // Clearing the page cache is the next step when a
            // restart still serves a stale or broken page; it
            // asks first and keeps the sign-in.
            152 -> confirmClearPageCache()
            // Forgetting the trail is the privacy neighbour of
            // clearing the cache: Back can no longer walk
            // through earlier chats, sign-in kept.
            153 -> confirmClearHistory()
            // Signing out locally is the last privacy step: cookies
            // and site storage go, account chats stay on the account.
            154 -> confirmSignOut()
            155 -> sharePage()
            156 -> copyPageAddress()
            157 -> savePageAddress()
            158 -> printPageAddress()
            159 -> readPageAddress()
            160 -> openPageAddressInBrowser()
            161 -> openCopiedAddress()
            162 -> showBookmarkedChats()
            163 -> bookmarkThisChat()
            164 -> removeBookmarkThisChat()
            165 -> openNewestBookmark()
            166 -> openOldestBookmark()
            167 -> removeOldestBookmark()
            168 -> renameBookmarkThisChat()
            169 -> renameNewestBookmark()
            170 -> renameOldestBookmark()
            171 -> removeNewestBookmark()
            172 -> copyChatText()
            173 -> shareChatText()
            174 -> saveChatText()
            175 -> saveMessageText()
            176 -> shareMessageText()
            177 -> printMessageText()
            178 -> printChat()
            179 -> openLastSavedFile()
            180 -> shareLastSavedFile()
            181 -> copyMessage()
            182 -> copyCodeBlock()
            183 -> shareCodeBlock()
            184 -> saveCodeBlock()
            185 -> printCodeBlock()
            186 -> copyTable()
            187 -> shareTable()
            188 -> saveTable()
            189 -> printTable()
            190 -> copyList()
            191 -> shareList()
            192 -> saveList()
            193 -> printList()
            194 -> copyQuote()
            195 -> shareQuote()
            196 -> saveQuote()
            197 -> printQuote()
            198 -> copyParagraph()
            199 -> shareParagraph()
            200 -> saveParagraph()
            201 -> printParagraph()
            202 -> copyFormula()
            203 -> shareFormula()
            204 -> saveFormula()
            205 -> printFormula()
            206 -> copySection()
            207 -> shareSectionText()
            208 -> saveSectionText()
            209 -> printSectionText()
            210 -> copyHeading()
            211 -> shareHeading()
            212 -> saveHeading()
            213 -> printHeading()
            214 -> copyHighlightedLink()
            215 -> shareHighlightedLink()
            216 -> saveHighlightedLink()
            217 -> printHighlightedLink()
            218 -> openHighlightedLink()
            219 -> readChat()
            220 -> readMessage()
            221 -> readSection()
            222 -> readList()
            223 -> readTable()
            224 -> readQuote()
            225 -> readParagraph()
            226 -> readFormula()
            227 -> readHeading()
            228 -> readCodeBlock()
            229 -> readHighlightedLink()
            230 -> readTypedText()
            231 -> pauseOrResumeReading()
            232 -> skipReading()
            233 -> regenerateReply()
            234 -> continueReply()
            235 -> replyVersion()
            236 -> rateReply()
            237 -> editMessage()
            238 -> clearTypedText()
            239 -> deleteLastWord()
            240 -> copyTypedText()
            241 -> cutTypedText()
            242 -> shareTypedText()
            243 -> saveTypedText()
            244 -> printTypedText()
            245 -> showKeptDraftChoices()
            246 -> undoTyping()
            247 -> redoTyping()
            248 -> caretEdge()
            249 -> showFindDialog()
            250 -> imageActionsFromMenu()
            251 -> showSignInHelp()
            252 -> showMenuSearch()
            253 -> showMenuRecent()
            254 -> showMenuAlphabetical()
            255 -> showHelp()
        }
    }

    /**
     * Lands the menu cursor on the entry last chosen and gives the
     * list its keypad manners (see MenuCursor): Up at the top wraps
     * to the bottom, Down at the bottom wraps to the top, and
     * Left/Right jump a page. Posted: setting the selection before
     * the window settles can lose it, same as focusPositiveButton.
     * The list's own key listener is used so the dialog-level
     * right-softkey handler stays untouched.
     */
    private fun applyMenuCursor(
        dialog: androidx.appcompat.app.AlertDialog,
        labels: Array<String>,
        startIndex: Int,
    ) {
        val count = labels.size
        val list = dialog.listView ?: return
        list.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) {
                false
            } else {
                val current = list.selectedItemPosition
                // A number key jumps to the next entry starting with
                // one of the letters printed on that key (2 is A-C,
                // 3 is D-F, ...); pressing it again steps to the
                // following match. Only a fresh press jumps, so
                // holding the key does not cycle the list, and the
                // key is always consumed here — in a menu it must
                // never fall through to typing behind the dialog.
                val digit = when (keyCode) {
                    KeyEvent.KEYCODE_2 -> 2
                    KeyEvent.KEYCODE_3 -> 3
                    KeyEvent.KEYCODE_4 -> 4
                    KeyEvent.KEYCODE_5 -> 5
                    KeyEvent.KEYCODE_6 -> 6
                    KeyEvent.KEYCODE_7 -> 7
                    KeyEvent.KEYCODE_8 -> 8
                    KeyEvent.KEYCODE_9 -> 9
                    else -> null
                }
                if (digit != null) {
                    if (event.repeatCount == 0) {
                        MenuCursor.letterJump(labels.toList(), current, digit)
                            ?.let { list.setSelection(it) }
                    }
                    return@setOnKeyListener true
                }
                val target = when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> MenuCursor.wrapTarget(
                        current, -1, count, event.repeatCount
                    )
                    KeyEvent.KEYCODE_DPAD_DOWN -> MenuCursor.wrapTarget(
                        current, 1, count, event.repeatCount
                    )
                    KeyEvent.KEYCODE_DPAD_LEFT ->
                        MenuCursor.pageJump(current, -1, count)
                    KeyEvent.KEYCODE_DPAD_RIGHT ->
                        MenuCursor.pageJump(current, 1, count)
                    else -> null
                }
                if (target == null || target == current) {
                    // No wrap/page move: Up/Down keep their normal
                    // one-step move; Left/Right at an end stay put
                    // instead of hunting for focus outside the list.
                    keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                        keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                } else {
                    list.setSelection(target)
                    true
                }
            }
        }
        val start = MenuCursor.sanitize(startIndex, count)
        list.post {
            list.requestFocus()
            list.setSelection(start)
        }
    }

    /**
     * Copy the whole conversation to the clipboard as plain text.
     * Share chat as text hands it to another app right now and Save
     * chat as text file keeps it in Download; this puts it on the
     * clipboard so it can be pasted wherever it is needed, the way
     * Copy message already does for one answer. Same extraction as
     * share and save, only on this explicit menu choice.
     */
    private fun copyChatText() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.conversationText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrEmpty()) {
                toast(activity.getString(R.string.keypad_no_chat_copy))
            } else {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT chat", text))
                toast(activity.getString(R.string.keypad_chat_copied, text.length))
            }
        }
    }

    /**
     * Share the whole conversation as plain text. Share page sends the
     * chat URL, which only opens for the signed-in owner; this sends the
     * messages themselves, so whoever receives it can actually read them.
     * Only on this explicit menu choice — nothing is extracted otherwise.
     */
    private fun shareChatText() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.conversationText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrEmpty()) {
                toast(activity.getString(R.string.keypad_no_chat_share))
            } else {
                activity.shareText(text, null)
            }
        }
    }

    /**
     * Save the whole conversation as a plain-text file in the Download
     * folder. Share chat as text hands it to another app right now;
     * this keeps a copy on the phone for offline reading or moving off
     * later. Same extraction as share, only on this explicit menu
     * choice; the filename carries the chat title and a timestamp.
     */
    private fun saveChatText() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.conversationText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrEmpty()) {
                toast(activity.getString(R.string.keypad_no_chat_save))
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(ChatSave.fileName(title, stamp), text + "\n")
            }
        }
    }

    /**
     * Save one message as a plain-text file in the Download folder:
     * the highlighted message when the highlight sits on or inside
     * one, else the newest answer — the same pick Copy message
     * makes. Save chat as text file keeps the whole conversation;
     * this keeps just the answer worth keeping, without copying it
     * to the clipboard and pasting it into another app first. Only
     * on this explicit menu choice.
     */
    private fun saveMessageText() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.messageText();") { value ->
            val picked = parsePickedMessage(value)
            if (picked == null) {
                toast(activity.getString(R.string.keypad_no_reply_save))
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(
                    ChatSave.messageFileName(title, stamp), picked.second + "\n"
                )
            }
        }
    }

    /**
     * Share one message as text: the highlighted message when the
     * highlight sits on or inside one, else the newest answer — the
     * same pick Copy message and Save message make. Share chat as
     * text sends the whole conversation; this sends just the one
     * answer worth passing on, without copying it to the clipboard
     * and pasting it into another app first. Only on this explicit
     * menu choice — nothing is extracted otherwise.
     */
    private fun shareMessageText() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.messageText();") { value ->
            val picked = parsePickedMessage(value)
            if (picked == null) {
                toast(activity.getString(R.string.keypad_no_reply_share))
            } else {
                activity.shareText(picked.second, null)
            }
        }
    }

    /**
     * Print one message, or save it as a PDF, through Android's
     * print screen: the highlighted message when the highlight
     * sits on or inside one, else the newest answer — the same
     * pick Copy, Save and Share message make. Print chat keeps
     * the whole page layout; this keeps just the one answer worth
     * paper, laid out as plain text by the same adapter printed
     * drafts use. The job name carries the chat title, never the
     * message. Only on this explicit menu choice.
     */
    private fun printMessageText() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.messageText();") { value ->
            val picked = parsePickedMessage(value)
            if (picked == null) {
                toast(activity.getString(R.string.keypad_no_reply_print))
            } else {
                val printManager = activity.getSystemService(
                    Context.PRINT_SERVICE
                ) as? PrintManager
                if (printManager == null) {
                    toast(
                        activity.getString(R.string.keypad_print_unavailable)
                    )
                } else {
                    try {
                        val jobName = PrintChat.messageJobName(title)
                        printManager.print(
                            jobName,
                            PrintTextAdapter(jobName, picked.second),
                            PrintAttributes.Builder().build(),
                        )
                    } catch (t: Throwable) {
                        toast(
                            activity.getString(
                                R.string.keypad_print_unavailable
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Print this chat, or save it as a PDF, through Android's print
     * screen. Save chat as text keeps the words; this keeps the page
     * layout (tables, code blocks, images as shown) for a printer or
     * a PDF file. Main view only, and only on a usable chat address
     * (OfflineRetry's rule): a sign-in page is never printed, and a
     * sign-in popup must be finished first so what prints is the
     * chat the user is looking at, not the page behind the popup.
     * Only on this explicit menu choice.
     */
    private fun printChat() {
        if (activity.popups.hasOpenPopup()) {
            toast(activity.getString(R.string.keypad_print_popup))
            return
        }
        val webView = activity.webViewOrNull ?: return
        if (OfflineRetry.usableChatUrl(webView.url) == null) {
            toast(activity.getString(R.string.keypad_no_chat_print))
            return
        }
        val printManager = activity.getSystemService(Context.PRINT_SERVICE)
            as? PrintManager
        if (printManager == null) {
            toast(activity.getString(R.string.keypad_print_unavailable))
            return
        }
        try {
            val jobName = PrintChat.jobName(webView.title)
            printManager.print(
                jobName,
                webView.createPrintDocumentAdapter(jobName),
                PrintAttributes.Builder().build(),
            )
        } catch (t: Throwable) {
            toast(activity.getString(R.string.keypad_print_unavailable))
        }
    }

    /**
     * Open the newest file FlipGPT saved into Download (saved chat,
     * image, page download) in whatever app handles it. A save ends
     * with a toast and nothing else, so without this the file is
     * only reachable by leaving for a file manager and hunting
     * through Download on the keypad. The remembered entry is
     * checked first: a file deleted since it was saved says so and
     * is forgotten instead of opening an empty viewer.
     */
    private fun openLastSavedFile() {
        val (entry, uri, mime) = resolveLastSavedFile() ?: return
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            activity.startActivity(view)
        } catch (e: ActivityNotFoundException) {
            toast(activity.getString(R.string.keypad_saved_file_no_app, entry.name))
        } catch (t: Throwable) {
            toast(activity.getString(R.string.keypad_saved_file_no_app, entry.name))
        }
    }

    /**
     * Send the newest saved file to someone (or another app)
     * through the share sheet. Opening it first just to share it
     * from the viewer is a detour a keypad does not need; the same
     * existence check as opening runs first, so a deleted file is
     * forgotten instead of shared as an empty attachment. The read
     * grant rides on the intent and its clip data, so whichever
     * app is picked can actually read the one file.
     */
    private fun shareLastSavedFile() {
        val (entry, uri, mime) = resolveLastSavedFile() ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, entry.name)
            clipData = ClipData.newUri(activity.contentResolver, entry.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            activity.startActivity(
                Intent.createChooser(
                    send,
                    activity.getString(R.string.keypad_share_saved_title, entry.name),
                )
            )
        } catch (e: ActivityNotFoundException) {
            toast(activity.getString(R.string.keypad_saved_file_no_share, entry.name))
        } catch (t: Throwable) {
            toast(activity.getString(R.string.keypad_saved_file_no_share, entry.name))
        }
    }

    /**
     * The remembered saved file as (entry, uri, mime), or null
     * after toasting why not: nothing saved yet, or the file was
     * deleted since (forgotten, so the next save starts clean).
     * Shared by opening and sharing so both refuse identically.
     */
    private fun resolveLastSavedFile(): Triple<LastSavedFile.Entry, Uri, String>? {
        val entry = LastSavedFile.unpack(
            activity.appPrefs.getString(App.PREF_LAST_SAVED_FILE, null)
        )
        if (entry == null) {
            toast(activity.getString(R.string.keypad_no_saved_file))
            return null
        }
        val uri: Uri = if (entry.isContentUri) {
            val parsed = Uri.parse(entry.location)
            val exists = runCatching {
                activity.contentResolver.query(parsed, null, null, null, null)
                    ?.use { it.moveToFirst() } == true
            }.getOrDefault(false)
            if (!exists) {
                forgetSavedFile(entry)
                return null
            }
            parsed
        } else {
            val file = File(entry.location)
            if (!file.isFile) {
                forgetSavedFile(entry)
                return null
            }
            try {
                FileProvider.getUriForFile(
                    activity, "${activity.packageName}.fileprovider", file
                )
            } catch (t: Throwable) {
                forgetSavedFile(entry)
                return null
            }
        }
        val mime = entry.mime.ifEmpty {
            val extension = entry.name.substringAfterLast('.', "")
                .lowercase(Locale.ROOT)
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?: "*/*"
        }
        return Triple(entry, uri, mime)
    }

    private fun forgetSavedFile(entry: LastSavedFile.Entry) {
        activity.appPrefs.edit().remove(App.PREF_LAST_SAVED_FILE).apply()
        toast(activity.getString(R.string.keypad_saved_file_gone, entry.name))
    }

    /**
     * Copy a message to the clipboard: the highlighted one when the
     * orange cursor sits on or inside a message (Next/Previous message
     * jump, or stepping into it), else the newest assistant reply. A
     * keypad phone has no touch text selection, so without this there
     * is no way to get a reply out of the page except sharing the
     * whole chat link — and an older answer was unreachable entirely.
     */
    private fun copyMessage() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.messageText();") { value ->
            val picked = parsePickedMessage(value)
            if (picked == null) {
                toast(activity.getString(R.string.keypad_no_reply))
            } else {
                val (highlighted, text) = picked
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT reply", text))
                toast(
                    activity.getString(
                        if (highlighted) {
                            R.string.keypad_message_copied
                        } else {
                            R.string.keypad_reply_copied
                        },
                        text.length,
                    )
                )
            }
        }
    }

    /**
     * The helper prefixes its pick with a one-line header
     * ("highlighted" or "last") so the toast can say which message
     * was taken; the message itself follows the first newline.
     */
    private fun parsePickedMessage(value: String?): Pair<Boolean, String>? {
        val raw = parseJsString(value) ?: return null
        val split = raw.indexOf('\n')
        if (split <= 0) return null
        val text = raw.substring(split + 1).trim()
        if (text.isEmpty()) return null
        return (raw.substring(0, split) == "highlighted") to text
    }

    /**
     * Copy a code block to the clipboard. Copy message takes the whole
     * answer, language header and prose included; the page's own copy
     * button on a code block is a small target buried in Left/Right
     * stepping. The helper picks the highlighted message's first block,
     * else the block on screen, else the newest reply's last block.
     * Leading indentation is kept; only trailing newlines go.
     */
    private fun copyCodeBlock() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.codeBlockText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_code))
            } else {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT code", text))
                toast(activity.getString(R.string.keypad_code_copied, text.length))
            }
        }
    }

    /**
     * Share a code block as text — the same block Copy code block
     * takes (highlighted message's first block, else the block on
     * screen, else the newest reply's last block), handed to the
     * share sheet so a snippet worth passing on goes to someone
     * directly, without copying it to the clipboard and pasting it
     * into another app first, and without sending the whole message
     * or chat around it. Only on this explicit menu choice.
     */
    private fun shareCodeBlock() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.codeBlockText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_code_share))
            } else {
                activity.shareText(text, null)
            }
        }
    }

    /**
     * Save a code block as a plain-text file in the Download
     * folder — the same block Copy code block and Share code
     * block take (highlighted message's first block, else the
     * block on screen, else the newest reply's last block).
     * Share hands it to another app right now; this keeps the
     * snippet on the phone for offline use or moving off later,
     * without saving the whole message or chat around it. The
     * filename carries the chat title and a timestamp. Only on
     * this explicit menu choice.
     */
    private fun saveCodeBlock() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.codeBlockText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_code_save))
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(
                    ChatSave.codeFileName(title, stamp), text + "\n"
                )
            }
        }
    }

    /**
     * Print a code block, or save it as a PDF — the same block
     * Copy, Share and Save code block take (highlighted message's
     * first block, else the block on screen, else the newest
     * reply's last block), laid out as plain text by the same
     * adapter printed messages and drafts use. Saving keeps it as
     * text in Download; this is for paper or a PDF of just the
     * snippet, without printing the whole message or chat around
     * it. The job name carries the chat title, never the code.
     * Only on this explicit menu choice.
     */
    private fun printCodeBlock() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.codeBlockText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_code_print))
            } else {
                val printManager = activity.getSystemService(
                    Context.PRINT_SERVICE
                ) as? PrintManager
                if (printManager == null) {
                    toast(
                        activity.getString(R.string.keypad_print_unavailable)
                    )
                } else {
                    try {
                        val jobName = PrintChat.codeJobName(title)
                        printManager.print(
                            jobName,
                            PrintTextAdapter(jobName, text),
                            PrintAttributes.Builder().build(),
                        )
                    } catch (t: Throwable) {
                        toast(
                            activity.getString(
                                R.string.keypad_print_unavailable
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Copy a table to the clipboard as tab-separated rows, so it
     * pastes into a spreadsheet or notes app with its columns intact.
     * Copy message mangles a table into run-on prose, and reading one
     * column by column on a 480px screen is the slow path. The helper
     * picks the highlighted message's first table, else the table on
     * screen, else the newest reply's last table.
     */
    private fun copyTable() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.tableText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_table))
            } else {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT table", text))
                toast(
                    activity.getString(
                        R.string.keypad_table_copied,
                        text.count { it == '\n' } + 1,
                        text.length,
                    )
                )
            }
        }
    }

    /**
     * Share a table as text — the same table Copy table takes
     * (highlighted message's first table, else the table on
     * screen, else the newest reply's last table), as
     * tab-separated rows handed to the share sheet, so figures
     * worth passing on go to someone directly with columns kept
     * apart, without copying to the clipboard and pasting into
     * another app first, and without sending the whole message
     * or chat around it. Only on this explicit menu choice.
     */
    private fun shareTable() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.tableText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_table_share))
            } else {
                activity.shareText(text, null)
            }
        }
    }

    /**
     * Save a table as a plain-text file in the Download folder —
     * the same table Copy table and Share table take (highlighted
     * message's first table, else the table on screen, else the
     * newest reply's last table), as tab-separated rows. Share
     * hands it to another app right now; this keeps the figures
     * on the phone for offline use or moving off later, without
     * saving the whole message or chat around it. The filename
     * carries the chat title and a timestamp. Only on this
     * explicit menu choice.
     */
    private fun saveTable() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.tableText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_table_save))
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(
                    ChatSave.tableFileName(title, stamp), text + "\n"
                )
            }
        }
    }

    /**
     * Print a table, or save it as a PDF — the same table Copy,
     * Share and Save table take (highlighted message's first
     * table, else the table on screen, else the newest reply's
     * last table), as rows with the columns kept apart, laid out
     * by the same adapter printed messages and code blocks use.
     * Saving keeps it as text in Download; this is for paper or
     * a PDF of just the figures, without printing the whole
     * message or chat around them. The job name carries the
     * chat title, never the table. Only on this explicit menu
     * choice.
     */
    private fun printTable() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.tableText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_table_print))
            } else {
                val printManager = activity.getSystemService(
                    Context.PRINT_SERVICE
                ) as? PrintManager
                if (printManager == null) {
                    toast(
                        activity.getString(R.string.keypad_print_unavailable)
                    )
                } else {
                    try {
                        val jobName = PrintChat.tableJobName(title)
                        printManager.print(
                            jobName,
                            PrintTextAdapter(jobName, text),
                            PrintAttributes.Builder().build(),
                        )
                    } catch (t: Throwable) {
                        toast(
                            activity.getString(
                                R.string.keypad_print_unavailable
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Copy a list to the clipboard as plain lines (bullets or
     * numbers, nested items indented), so steps from a reply paste
     * into notes or another chat keeping their shape. Copy message
     * flattens a list into run-on prose. The helper picks the
     * highlighted list/message's first list, else the list on
     * screen, else the newest reply's last list — message lists
     * only, never page navigation.
     */
    private fun copyList() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.listText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_list))
            } else {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT list", text))
                toast(
                    activity.getString(
                        R.string.keypad_list_copied,
                        text.count { it == '\n' } + 1,
                        text.length,
                    )
                )
            }
        }
    }

    /**
     * Share a list as text — the same list Copy list takes
     * (highlighted list/message's first list, else the list on
     * screen, else the newest reply's last list), as bullet or
     * numbered lines with nested items indented, handed to the
     * share sheet so steps worth passing on go to someone directly
     * keeping their shape, without copying to the clipboard and
     * pasting into another app first, and without sending the
     * whole message or chat around it. Only on this explicit menu
     * choice.
     */
    private fun shareList() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.listText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_list_share))
            } else {
                activity.shareText(text, null)
            }
        }
    }

    /**
     * Save a list as a plain-text file in the Download folder —
     * the same list Copy list and Share list take (highlighted
     * list/message's first list, else the list on screen, else
     * the newest reply's last list), as bullet or numbered lines
     * with nested items indented. Share hands it to another app
     * right now; this keeps the steps on the phone for offline
     * use or moving off later, without saving the whole message
     * or chat around it. The filename carries the chat title and
     * a timestamp. Only on this explicit menu choice.
     */
    private fun saveList() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.listText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_list_save))
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(
                    ChatSave.listFileName(title, stamp), text + "\n"
                )
            }
        }
    }

    /**
     * Print a list (or save it as a PDF from the print screen) —
     * the same list Copy/Share/Save list take (highlighted
     * list/message's first list, else the list on screen, else
     * the newest reply's last list), as bullet or numbered lines
     * with nested items indented, laid out by the same adapter
     * printed messages, code blocks and tables use. Saving keeps
     * it as text in Download; this is for paper or a PDF of just
     * the steps, without printing the whole message or chat
     * around them. The job name carries the chat title, never
     * the list. Only on this explicit menu choice.
     */
    private fun printList() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.listText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_list_print))
            } else {
                val printManager = activity.getSystemService(
                    Context.PRINT_SERVICE
                ) as? PrintManager
                if (printManager == null) {
                    toast(
                        activity.getString(R.string.keypad_print_unavailable)
                    )
                } else {
                    try {
                        val jobName = PrintChat.listJobName(title)
                        printManager.print(
                            jobName,
                            PrintTextAdapter(jobName, text),
                            PrintAttributes.Builder().build(),
                        )
                    } catch (t: Throwable) {
                        toast(
                            activity.getString(
                                R.string.keypad_print_unavailable
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Copy a quote to the clipboard as quoted lines (each line
     * starts with "> "), so a cited passage pastes into notes or
     * another chat still marked as a quote. Copy message flattens
     * it into the surrounding prose. The helper picks the
     * highlighted quote/message's first quote, else the quote on
     * screen, else the newest reply's last quote — message quotes
     * only.
     */
    private fun copyQuote() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.quoteText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_quote))
            } else {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT quote", text))
                toast(
                    activity.getString(
                        R.string.keypad_quote_copied,
                        text.count { it == '\n' } + 1,
                        text.length,
                    )
                )
            }
        }
    }

    /**
     * Share a quote as text — the same quoted passage Copy quote
     * and Read quote aloud take (highlighted quote/message's first
     * quote, else the quote on screen, else the newest reply's last
     * quote), each line still marked as a quote — so a cited passage
     * goes to someone directly, without copying it to the clipboard
     * and pasting it into another app first, and without sending the
     * whole message or chat around it. Only on this explicit menu
     * choice. Next/Previous quote picks an older one.
     */
    private fun shareQuote() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.quoteText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_quote_share))
            } else {
                activity.shareText(text, null)
            }
        }
    }

    /**
     * Save a quote as a plain-text file in the Download folder —
     * the same quoted passage Copy quote and Share quote take
     * (highlighted quote/message's first quote, else the quote on
     * screen, else the newest reply's last quote), each line still
     * marked as a quote. Share hands it to another app right now;
     * this keeps the cited passage on the phone for offline use
     * or moving off later, without saving the whole message or
     * chat around it. The filename carries the chat title and a
     * timestamp. Only on this explicit menu choice. Next/Previous
     * quote picks an older one.
     */
    private fun saveQuote() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.quoteText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_quote_save))
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(
                    ChatSave.quoteFileName(title, stamp), text + "\n"
                )
            }
        }
    }


    /**
     * Print a quote (or save it as a PDF from the print screen) —
     * the same quoted passage Copy/Share/Save quote take
     * (highlighted quote/message's first quote, else the quote on
     * screen, else the newest reply's last quote), each line still
     * marked as a quote, laid out by the same adapter printed
     * messages, code blocks, tables and lists use. Saving keeps it
     * as text in Download; this is for paper or a PDF of just the
     * cited passage, without printing the whole message or chat
     * around it. The job name carries the chat title, never the
     * quote. Only on this explicit menu choice.
     */
    private fun printQuote() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.quoteText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_quote_print))
            } else {
                val printManager = activity.getSystemService(
                    Context.PRINT_SERVICE
                ) as? PrintManager
                if (printManager == null) {
                    toast(
                        activity.getString(R.string.keypad_print_unavailable)
                    )
                } else {
                    try {
                        val jobName = PrintChat.quoteJobName(title)
                        printManager.print(
                            jobName,
                            PrintTextAdapter(jobName, text),
                            PrintAttributes.Builder().build(),
                        )
                    } catch (t: Throwable) {
                        toast(
                            activity.getString(
                                R.string.keypad_print_unavailable
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Copy one paragraph of prose to the clipboard, so the passage
     * that matters pastes into notes without the whole message
     * around it. The helper picks the highlighted paragraph (or a
     * highlighted message's first paragraph), else the paragraph
     * on screen, else the newest reply's last paragraph — message
     * prose only, never a paragraph inside a list, quote or table.
     * Next/Previous paragraph picks an older one first.
     */
    private fun copyParagraph() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.paragraphText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_paragraph))
            } else {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT paragraph", text))
                toast(
                    activity.getString(
                        R.string.keypad_paragraph_copied,
                        text.length,
                    )
                )
            }
        }
    }

    /**
     * Share one paragraph of prose as text — the same passage
     * Copy paragraph takes (the highlighted paragraph, else the
     * paragraph on screen, else the last one in the newest reply),
     * message prose only — so a single passage goes to someone
     * directly, without copying it to the clipboard and pasting it
     * into another app first, and without sending the whole
     * message or chat around it. Only on this explicit menu
     * choice. Next/Previous paragraph picks an older one.
     */
    private fun shareParagraph() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.paragraphText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_paragraph_share))
            } else {
                activity.shareText(text, null)
            }
        }
    }

    /**
     * Save one paragraph of prose as a plain-text file in the
     * Download folder — the same passage Copy paragraph and
     * Share paragraph take (the highlighted paragraph, else the
     * paragraph on screen, else the last one in the newest
     * reply), message prose only. Share hands it to another app
     * right now; this keeps the passage on the phone for offline
     * use or moving off later, without saving the whole message
     * or chat around it. The filename carries the chat title and
     * a timestamp. Only on this explicit menu choice.
     * Next/Previous paragraph picks an older one.
     */
    private fun saveParagraph() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.paragraphText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_paragraph_save))
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(
                    ChatSave.paragraphFileName(title, stamp), text + "\n"
                )
            }
        }
    }

    /**
     * Print one paragraph of prose (or save it as a PDF from the
     * print screen) — the same passage Copy/Share/Save paragraph
     * take (the highlighted paragraph, else the paragraph on
     * screen, else the last one in the newest reply), laid out by
     * the same adapter printed messages, code blocks, tables,
     * lists and quotes use. Saving keeps it as text in Download;
     * this is for paper or a PDF of just that passage, without
     * printing the whole message or chat around it. The job name
     * carries the chat title, never the paragraph. Only on this
     * explicit menu choice. Next/Previous paragraph picks an
     * older one first.
     */
    private fun printParagraph() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.paragraphText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_paragraph_print))
            } else {
                val printManager = activity.getSystemService(
                    Context.PRINT_SERVICE
                ) as? PrintManager
                if (printManager == null) {
                    toast(
                        activity.getString(R.string.keypad_print_unavailable)
                    )
                } else {
                    try {
                        val jobName = PrintChat.paragraphJobName(title)
                        printManager.print(
                            jobName,
                            PrintTextAdapter(jobName, text),
                            PrintAttributes.Builder().build(),
                        )
                    } catch (t: Throwable) {
                        toast(
                            activity.getString(
                                R.string.keypad_print_unavailable
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Copy one formula from a message as LaTeX source, so the
     * maths pastes into notes or another chat as code instead of
     * the garbled symbols a plain message copy makes of it. The
     * helper picks the formula under the highlight (or a
     * highlighted message's first formula), else the one on
     * screen, else the last one in the newest reply, wrapped in
     * dollar signs the way it was written.
     */
    private fun copyFormula() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.formulaText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_formula))
            } else {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT formula", text))
                toast(
                    activity.getString(
                        R.string.keypad_formula_copied,
                        text.length,
                    )
                )
            }
        }
    }

    /**
     * Share one formula as text — the same LaTeX source Copy
     * formula takes (the formula under the highlight, else the
     * one on screen, else the last one in the newest reply),
     * dollar signs and all — so the maths goes to someone
     * directly, without copying it to the clipboard and pasting
     * it into another app first, and without sending the whole
     * message or chat around it. Only on this explicit menu
     * choice.
     */
    private fun shareFormula() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.formulaText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_formula_share))
            } else {
                activity.shareText(text, null)
            }
        }
    }

    /**
     * Save one formula as a plain-text file in the Download
     * folder — the same LaTeX source Copy formula and Share
     * formula take (the formula under the highlight, else the
     * one on screen, else the last one in the newest reply),
     * dollar signs and all. Share hands it to another app right
     * now; this keeps the maths on the phone for offline use or
     * moving off later, without saving the whole message or
     * chat around it. The filename carries the chat title and a
     * timestamp. Only on this explicit menu choice.
     */
    private fun saveFormula() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.formulaText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_formula_save))
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(
                    ChatSave.formulaFileName(title, stamp), text + "\n"
                )
            }
        }
    }

    /**
     * Print one formula (or save it as a PDF from the print
     * screen) — the same LaTeX source Copy/Share/Save formula
     * take (the formula under the highlight, else the one on
     * screen, else the last one in the newest reply), dollar
     * signs and all, laid out by the same adapter printed
     * messages, code blocks, tables, lists, quotes and
     * paragraphs use. Saving keeps it as text in Download;
     * this is for paper or a PDF of just that formula, without
     * printing the whole message or chat around it. The job
     * name carries the chat title, never the formula. Only on
     * this explicit menu choice. Next/Previous formula picks
     * an older one first.
     */
    private fun printFormula() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.formulaText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_formula_print))
            } else {
                val printManager = activity.getSystemService(
                    Context.PRINT_SERVICE
                ) as? PrintManager
                if (printManager == null) {
                    toast(
                        activity.getString(R.string.keypad_print_unavailable)
                    )
                } else {
                    try {
                        val jobName = PrintChat.formulaJobName(title)
                        printManager.print(
                            jobName,
                            PrintTextAdapter(jobName, text),
                            PrintAttributes.Builder().build(),
                        )
                    } catch (t: Throwable) {
                        toast(
                            activity.getString(
                                R.string.keypad_print_unavailable
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Copy just one heading line from a reply — the title of the
     * section being read — so it pastes into notes or a search
     * without the whole section under it. The helper picks the
     * same heading Copy section would start from (highlighted
     * heading, the section the cursor sits in, or a highlighted
     * message's first heading), else the heading at the reading
     * line, else the newest reply's first heading — message
     * headings only, never page chrome. Next/Previous heading
     * lands the cursor first to choose an older one.
     */
    private fun copyHeading() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.headingText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_heading))
            } else {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT heading", text))
                toast(
                    activity.getString(
                        R.string.keypad_heading_copied,
                        text.length,
                    )
                )
            }
        }
    }

    /**
     * Share just one heading line from a reply — the same
     * heading Copy heading takes (highlighted heading, the
     * section the cursor sits in, or a highlighted message's
     * first heading; else the heading at the reading line, the
     * first on screen, then the newest reply's first) — so the
     * title of the section being read goes to someone directly,
     * without copying it and pasting it into another app first,
     * and without sending the section under it. Only on this
     * explicit menu choice.
     */
    private fun shareHeading() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.headingText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_heading_share))
            } else {
                activity.shareText(text, null)
            }
        }
    }

    /**
     * Save just one heading line from a reply as a plain-text
     * file in the Download folder — the same heading Copy
     * heading and Share heading take (highlighted heading, the
     * section the cursor sits in, or a highlighted message's
     * first heading; else the heading at the reading line, the
     * first on screen, then the newest reply's first). Share
     * hands it to another app right now; this keeps the title
     * of the section being read on the phone, without saving
     * the section under it. The filename carries the heading
     * itself and a timestamp. Only on this explicit menu
     * choice. Next/Previous heading picks an older heading.
     */
    private fun saveHeading() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.headingText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_heading_save))
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(
                    ChatSave.headingFileName(text, stamp), text + "\n"
                )
            }
        }
    }

    /**
     * Print just one heading line from a reply (or save it as a
     * PDF from the print screen) — the same heading Copy heading,
     * Share heading, Save heading and Read heading aloud take
     * (highlighted heading, the section the cursor sits in, or a
     * highlighted message's first heading; else the heading at
     * the reading line, the first on screen, then the newest
     * reply's first), laid out by the same adapter printed
     * sections use. Saving keeps it as text in Download; this is
     * for paper or a PDF of just that title line, without the
     * section under it. The job name carries the chat title,
     * never the heading. Only on this explicit menu choice.
     * Next/Previous heading picks an older heading.
     */
    private fun printHeading() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.headingText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_heading_print))
            } else {
                val printManager = activity.getSystemService(
                    Context.PRINT_SERVICE
                ) as? PrintManager
                if (printManager == null) {
                    toast(
                        activity.getString(R.string.keypad_print_unavailable)
                    )
                } else {
                    try {
                        val jobName = PrintChat.headingJobName(title)
                        printManager.print(
                            jobName,
                            PrintTextAdapter(jobName, text),
                            PrintAttributes.Builder().build(),
                        )
                    } catch (t: Throwable) {
                        toast(
                            activity.getString(
                                R.string.keypad_print_unavailable
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Copy one section of a reply — its heading plus everything
     * under it until the next heading at the same level — so the
     * part that matters pastes into notes without the whole answer
     * around it. The helper picks the highlighted heading (or the
     * section the cursor sits in, or a highlighted message's first
     * section), else the section at the reading line, else the
     * newest reply's first section — message headings only, never
     * page chrome. Next/Previous heading lands the cursor first to
     * choose an older section.
     */
    private fun copySection() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.sectionText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_section))
            } else {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT section", text))
                toast(
                    activity.getString(
                        R.string.keypad_section_copied,
                        text.count { it == '\n' } + 1,
                        text.length,
                    )
                )
            }
        }
    }

    /**
     * Share one section of a reply as text — the same headed part
     * Copy section and Read section aloud take (highlighted heading,
     * section the cursor sits in, else the section at the reading
     * line, else the newest reply's first section) — so the part
     * worth passing on goes to someone directly, without copying it
     * to the clipboard and pasting it into another app first, and
     * without sending the whole message or chat around it. Only on
     * this explicit menu choice — nothing is extracted otherwise.
     * Next/Previous heading picks an older section.
     */
    private fun shareSectionText() {
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.sectionText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_section_share))
            } else {
                activity.shareText(text, null)
            }
        }
    }

    /**
     * Save one section of a reply as a plain-text file in the
     * Download folder — the same headed part Copy section, Share
     * section and Read section aloud take (highlighted heading,
     * section the cursor sits in, else the section at the reading
     * line, else the newest reply's first section). Share section
     * hands it to another app right now; this keeps it on the phone
     * for offline reading or moving off later, without saving the
     * whole message or chat around it. The filename carries the
     * section heading (else the chat title) and a timestamp. Only
     * on this explicit menu choice. Next/Previous heading picks an
     * older section.
     */
    private fun saveSectionText() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.sectionText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_section_save))
            } else {
                val heading = text.lineSequence().firstOrNull { it.isNotBlank() }
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                activity.downloads.saveTextFile(
                    ChatSave.sectionFileName(heading ?: title, stamp), text + "\n"
                )
            }
        }
    }

    /**
     * Print one section of a reply (or save it as a PDF from the
     * print screen) — the same headed part Copy section, Share
     * section, Save section and Read section aloud take
     * (highlighted heading, section the cursor sits in, else the
     * section at the reading line, else the newest reply's first
     * section), laid out by the same adapter printed messages,
     * code blocks, tables, lists, quotes, paragraphs and
     * formulas use. Saving keeps it as text in Download; this is
     * for paper or a PDF of just that section, without printing
     * the whole message or chat around it. The job name carries
     * the chat title, never the section. Only on this explicit
     * menu choice. Next/Previous heading picks an older section.
     */
    private fun printSectionText() {
        val webView = activity.webViewOrNull ?: return
        val title = webView.title
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.sectionText();") { value ->
            val text = parseJsString(value)?.trimEnd('\n', '\r')
            if (text.isNullOrBlank()) {
                toast(activity.getString(R.string.keypad_no_section_print))
            } else {
                val printManager = activity.getSystemService(
                    Context.PRINT_SERVICE
                ) as? PrintManager
                if (printManager == null) {
                    toast(
                        activity.getString(R.string.keypad_print_unavailable)
                    )
                } else {
                    try {
                        val jobName = PrintChat.sectionJobName(title)
                        printManager.print(
                            jobName,
                            PrintTextAdapter(jobName, text),
                            PrintAttributes.Builder().build(),
                        )
                    } catch (t: Throwable) {
                        toast(
                            activity.getString(
                                R.string.keypad_print_unavailable
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Share this page's address, or copy it. Share page used to
     * hand over whatever address the main view was on — including
     * a sign-in page, whose address can carry one-time parameters
     * nobody should receive — and copying the chat's own address
     * (to paste into another app) was impossible: Copy highlighted
     * link only takes a link in a reply, and there is no address
     * bar to long-press. Both now take only a usable chat address
     * (OfflineRetry's rule: https on the site host, never /auth/),
     * from the main view even while a sign-in popup is open.
     */
    private fun sharePage() {
        val url = OfflineRetry.usableChatUrl(activity.webViewOrNull?.url)
        if (url == null) {
            toast(activity.getString(R.string.keypad_no_address_share))
        } else {
            activity.shareText(null, url)
        }
    }

    private fun copyPageAddress() {
        val url = OfflineRetry.usableChatUrl(activity.webViewOrNull?.url)
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager
        if (url == null || clipboard == null) {
            toast(activity.getString(R.string.keypad_no_address_copy))
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("FlipGPT chat", url))
        toast(activity.getString(R.string.keypad_address_copied))
    }

    /**
     * Save this chat's address as a plain-text file in the
     * Download folder. Copying keeps it on the clipboard and
     * Share page hands it to another app right now; this keeps
     * the address on the phone for later — moving it off the
     * phone, or opening it again after the chat has scrolled
     * out of history — without keeping the whole conversation.
     * Same usable-address rule as copy and share: only a chat
     * address from the main view, never a sign-in address with
     * one-time parameters. The filename carries the chat title,
     * never the address itself. Only on this explicit menu
     * choice.
     */
    private fun savePageAddress() {
        val webView = activity.webViewOrNull
        val url = OfflineRetry.usableChatUrl(webView?.url)
        if (url == null) {
            toast(activity.getString(R.string.keypad_no_address_save))
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        activity.downloads.saveTextFile(
            ChatSave.addressFileName(webView?.title, stamp), url + "\n"
        )
    }

    /**
     * Print this chat's address (or save it as a PDF from the
     * print screen). Copying keeps it on the clipboard, sharing
     * hands it to another app and saving keeps it as text in
     * Download; this is for paper or a PDF of just the address,
     * without printing the whole conversation around it. Same
     * usable-address rule as copy, share and save: only a chat
     * address from the main view, never a sign-in address with
     * one-time parameters. The job name carries the chat title,
     * never the address itself. Only on this explicit menu
     * choice.
     */
    private fun printPageAddress() {
        val webView = activity.webViewOrNull
        val url = OfflineRetry.usableChatUrl(webView?.url)
        if (url == null) {
            toast(activity.getString(R.string.keypad_no_address_print))
            return
        }
        val printManager = activity.getSystemService(
            Context.PRINT_SERVICE
        ) as? PrintManager
        if (printManager == null) {
            toast(activity.getString(R.string.keypad_print_unavailable))
            return
        }
        try {
            val jobName = PrintChat.addressJobName(webView?.title)
            printManager.print(
                jobName,
                PrintTextAdapter(jobName, url),
                PrintAttributes.Builder().build(),
            )
        } catch (t: Throwable) {
            toast(activity.getString(R.string.keypad_print_unavailable))
        }
    }

    /**
     * Read this chat's address aloud. Copying, sharing, saving
     * and printing hand the address to something else, but
     * confirming which chat is open meant looking at the screen;
     * this speaks it, so it can be heard hands-free.
     * [ReadAloud.linkForSpeech] speaks the site and page path
     * while leaving any query string unspoken, like Read
     * highlighted link aloud. Same usable-address rule as copy,
     * share, save and print: only a chat address from the main
     * view, never a sign-in address with one-time parameters —
     * and while a sign-in popup is open it refuses outright, so
     * nothing about that sign-in is ever spoken. While anything
     * is already reading, this entry stops it, like the other
     * reads. Only on this explicit menu choice.
     */
    private fun readPageAddress() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        if (activity.popups.hasOpenPopup()) {
            toast(activity.getString(R.string.keypad_read_address_popup))
            return
        }
        val url = OfflineRetry.usableChatUrl(activity.webViewOrNull?.url)
        val text = ReadAloud.linkForSpeech(url)
        if (url == null || text.isEmpty() ||
            ReadAloud.chunks(text).isEmpty()
        ) {
            toast(activity.getString(R.string.keypad_no_address_read))
        } else {
            speakReply(text)
        }
    }

    /**
     * Open this chat in the phone browser. Copying, sharing,
     * saving, printing and reading the address all hand it to
     * something else, but opening the same chat outside FlipGPT
     * meant copying the address, switching apps and pasting it
     * there. Same usable-address rule as copy, share, save,
     * print and read: only a chat address from the main view,
     * never a sign-in address with one-time parameters — and
     * while a sign-in popup is open it refuses outright, so
     * leaving for the browser never strands that sign-in
     * half-done. The chat here stays where it is. Only on this
     * explicit menu choice.
     */
    private fun openPageAddressInBrowser() {
        if (activity.popups.hasOpenPopup()) {
            toast(activity.getString(R.string.keypad_open_address_browser_popup))
            return
        }
        val url = OfflineRetry.usableChatUrl(activity.webViewOrNull?.url)
        if (url == null) {
            toast(activity.getString(R.string.keypad_no_address_browser))
        } else {
            activity.openInBrowser(url)
        }
    }

    /**
     * Open a chat address someone sent to the phone. Copy chat
     * address and Share page send this chat's address out, but an
     * incoming one was stranded: no address bar to paste into, and
     * Paste into message only drops text in the box. The clipboard
     * is searched for the first usable chat address (CopiedAddress:
     * https on the site host, never a sign-in address, never a
     * foreign look-alike), then a confirm shows exactly what would
     * open, starting on Cancel — opening leaves the current chat
     * (Back returns), so it must never happen by reflex. Refuses
     * while typing, like Forward, and while a sign-in popup is up:
     * loading the main page behind that popup would strand the
     * sign-in half-done.
     */
    private fun openCopiedAddress() {
        if (activity.popups.hasOpenPopup()) {
            toast(activity.getString(R.string.keypad_open_address_popup))
            return
        }
        val webView = activity.webViewOrNull ?: return
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager
        val text = clipboard?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(activity)
            ?.toString()
        val url = CopiedAddress.extract(text)
        if (url == null) {
            toast(activity.getString(R.string.keypad_no_copied_address))
            return
        }
        if (url == OfflineRetry.usableChatUrl(webView.url)) {
            toast(activity.getString(R.string.keypad_address_already_here))
            return
        }
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.isEditing();"
        ) { value ->
            if (value == "true") {
                toast(activity.getString(R.string.keypad_open_address_typing))
            } else {
                val dialog = MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.keypad_open_address_title)
                    .setMessage(
                        activity.getString(
                            R.string.keypad_open_address_body, url,
                        )
                    )
                    .setPositiveButton(R.string.keypad_open_address_confirm) { _, _ ->
                        commitPending()
                        webView.loadUrl(url)
                        toast(
                            activity.getString(R.string.keypad_address_opening)
                        )
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .create()
                dialog.rightSoftkeyIsBack()
                dialog.show()
                // Cancel starts focused: Center by reflex opens
                // nothing; leaving this chat takes a deliberate move.
                dialog.focusNegativeButton()
            }
        }
    }

    /**
     * Bookmarked chats from the menu: finding a chat again meant
     * opening the drawer and stepping through the whole history,
     * or searching by name every time. This pins the chats that
     * matter to a short list kept in FlipGPT's own preferences
     * (ChatBookmarks: only a usable chat address is ever stored,
     * never a sign-in address). The list opens with bookmarking
     * the chat on screen, then the bookmarks newest first, then
     * removing one. Opening a bookmark refuses while typing and
     * while a sign-in popup is up, like Open copied chat address,
     * so a draft or a half-done sign-in is never stranded.
     */
    private fun bookmarkedChats(): List<ChatBookmarks.Entry> =
        ChatBookmarks.parse(
            activity.appPrefs.getString(App.PREF_CHAT_BOOKMARKS, null)
        )

    private fun saveBookmarkedChats(entries: List<ChatBookmarks.Entry>) {
        activity.appPrefs.edit()
            .putString(App.PREF_CHAT_BOOKMARKS, ChatBookmarks.serialize(entries))
            .apply()
    }

    private fun showBookmarkedChats() {
        val entries = bookmarkedChats()
        val items = mutableListOf(
            activity.getString(R.string.keypad_bookmark_this)
        )
        items += entries.map { it.title }
        if (entries.isNotEmpty()) {
            items += activity.getString(R.string.keypad_bookmark_remove)
        }
        val labels = items.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_bookmarks_title)
            .setItems(labels) { _, which ->
                when {
                    which == 0 -> bookmarkThisChat()
                    which <= entries.size -> openBookmarkedChat(entries[which - 1])
                    else -> showRemoveBookmark(entries)
                }
            }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        applyMenuCursor(dialog, labels, 0)
    }

    private fun bookmarkThisChat() {
        if (activity.popups.hasOpenPopup()) {
            toast(activity.getString(R.string.keypad_bookmark_popup))
            return
        }
        val webView = activity.webViewOrNull ?: return
        val (result, entries) = ChatBookmarks.add(
            bookmarkedChats(), webView.title, webView.url,
        )
        when (result) {
            ChatBookmarks.AddResult.ADDED -> {
                saveBookmarkedChats(entries)
                toast(activity.getString(R.string.keypad_bookmarked))
            }
            ChatBookmarks.AddResult.ALREADY ->
                toast(activity.getString(R.string.keypad_bookmark_already))
            ChatBookmarks.AddResult.FULL -> toast(
                activity.getString(
                    R.string.keypad_bookmarks_full,
                    ChatBookmarks.MAX_BOOKMARKS,
                )
            )
            ChatBookmarks.AddResult.UNUSABLE ->
                toast(activity.getString(R.string.keypad_no_chat_bookmark))
        }
    }

    /**
     * Removing this chat's bookmark straight from the menu:
     * Bookmark this chat got a direct entry, but taking the pin
     * off again still meant opening Bookmarked chats, choosing
     * Remove a bookmark, then finding this chat in that list.
     * Same rules as bookmarking: never while a sign-in popup is
     * up, only a usable chat address matches, and removal still
     * asks first starting on Cancel (confirmRemoveBookmark).
     */
    private fun removeBookmarkThisChat() {
        if (activity.popups.hasOpenPopup()) {
            toast(activity.getString(R.string.keypad_bookmark_popup))
            return
        }
        val webView = activity.webViewOrNull ?: return
        val entry = ChatBookmarks.find(bookmarkedChats(), webView.url)
        if (entry == null) {
            toast(
                activity.getString(
                    if (OfflineRetry.usableChatUrl(webView.url) == null) {
                        R.string.keypad_no_chat_bookmark
                    } else {
                        R.string.keypad_bookmark_not_bookmarked
                    }
                )
            )
            return
        }
        confirmRemoveBookmark(entry)
    }

    /**
     * Jumping straight to the newest bookmark: the pin most
     * recently made is usually the chat being returned to, yet
     * reaching it meant opening Bookmarked chats and stepping
     * past Bookmark this chat every time. Same guards as opening
     * from the list (sign-in popup, typing, already here) via
     * openBookmarkedChat; an empty list says how to pin one.
     */
    private fun openNewestBookmark() {
        val entry = bookmarkedChats().firstOrNull()
        if (entry == null) {
            toast(activity.getString(R.string.keypad_bookmarks_none))
            return
        }
        openBookmarkedChat(entry)
    }

    /**
     * Jumping straight to the oldest bookmark: the list is
     * newest first, so the earliest pin sits at the very bottom
     * of Bookmarked chats — the longest keypad walk in that list.
     * Same guards as opening from the list via openBookmarkedChat;
     * an empty list says how to pin one.
     */
    private fun openOldestBookmark() {
        val entry = bookmarkedChats().lastOrNull()
        if (entry == null) {
            toast(activity.getString(R.string.keypad_bookmarks_none))
            return
        }
        openBookmarkedChat(entry)
    }

    /**
     * Removing the oldest bookmark straight from the menu: the
     * earliest pin is the one pruning usually wants gone, yet it
     * sits at the very bottom of the newest-first list, behind
     * opening Bookmarked chats and Remove a bookmark. Same
     * confirm as removing from the list (asks first, starting on
     * Cancel; the chat itself stays in history); an empty list
     * says how to pin one.
     */
    private fun removeOldestBookmark() {
        val entry = bookmarkedChats().lastOrNull()
        if (entry == null) {
            toast(activity.getString(R.string.keypad_bookmarks_none))
            return
        }
        confirmRemoveBookmark(entry)
    }

    /**
     * Removing the newest bookmark straight from the menu: a pin
     * made by mistake is the newest one, and once you have moved
     * on from that chat, undoing it meant opening Bookmarked
     * chats, choosing Remove a bookmark, then picking it from
     * that list. Same confirm as removing from the list (asks
     * first, starting on Cancel; the chat itself stays in
     * history); an empty list says how to pin one.
     */
    private fun removeNewestBookmark() {
        val entry = bookmarkedChats().firstOrNull()
        if (entry == null) {
            toast(activity.getString(R.string.keypad_bookmarks_none))
            return
        }
        confirmRemoveBookmark(entry)
    }

    /**
     * Retitling this chat's bookmark straight from the menu: the
     * name is captured when the chat is pinned, so renaming the
     * chat later leaves the pin stale, and a chat pinned under a
     * generic page title reads the same as every other such pin.
     * Same guards as bookmarking (never while a sign-in popup is
     * up, only a usable chat address matches); the box starts on
     * the current name, blank when that name is only the generic
     * fallback, and is wired like the menu search box, so
     * multi-tap types and Center saves. A blank name keeps the
     * old one instead of flattening it to the fallback.
     */
    private fun renameBookmarkThisChat() {
        if (activity.popups.hasOpenPopup()) {
            toast(activity.getString(R.string.keypad_bookmark_popup))
            return
        }
        val webView = activity.webViewOrNull ?: return
        val entry = ChatBookmarks.find(bookmarkedChats(), webView.url)
        if (entry == null) {
            toast(
                activity.getString(
                    if (OfflineRetry.usableChatUrl(webView.url) == null) {
                        R.string.keypad_no_chat_bookmark
                    } else {
                        R.string.keypad_bookmark_not_bookmarked
                    }
                )
            )
            return
        }
        showRenameBookmark(entry)
    }

    /**
     * Retitling the newest bookmark straight from the menu: a
     * fresh pin often carries the page generic title, and fixing
     * that meant opening the chat first just to rename its pin.
     * Same box as renaming this chat pin; an empty list says how
     * to pin one.
     */
    private fun renameNewestBookmark() {
        val entry = bookmarkedChats().firstOrNull()
        if (entry == null) {
            toast(activity.getString(R.string.keypad_bookmarks_none))
            return
        }
        showRenameBookmark(entry)
    }

    /**
     * Retitling the oldest bookmark straight from the menu: the
     * earliest pin sits at the bottom of the newest-first list,
     * and its captured title is the likeliest to have gone stale.
     * Same box as renaming this chat pin; an empty list says how
     * to pin one.
     */
    private fun renameOldestBookmark() {
        val entry = bookmarkedChats().lastOrNull()
        if (entry == null) {
            toast(activity.getString(R.string.keypad_bookmarks_none))
            return
        }
        showRenameBookmark(entry)
    }

    private fun showRenameBookmark(entry: ChatBookmarks.Entry) {
        val input = EditText(activity).apply {
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            hint = activity.getString(R.string.keypad_bookmark_rename_hint)
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            if (entry.title != ChatBookmarks.FALLBACK_TITLE) {
                setText(entry.title)
                setSelection(text.length)
            }
        }
        var submitted = false
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        fun submit() {
            if (submitted) return
            submitted = true
            val name = input.text?.toString().orEmpty()
            dialog.dismiss()
            if (name.isBlank()) {
                toast(activity.getString(R.string.keypad_bookmark_rename_blank))
                return
            }
            val renamed = ChatBookmarks.rename(bookmarkedChats(), entry.url, name)
            if (renamed == null) {
                toast(activity.getString(R.string.keypad_bookmark_not_bookmarked))
                return
            }
            if (renamed.first.title == entry.title) {
                toast(activity.getString(R.string.keypad_bookmark_rename_same))
                return
            }
            saveBookmarkedChats(renamed.second)
            toast(
                activity.getString(
                    R.string.keypad_bookmark_renamed, renamed.first.title,
                )
            )
        }
        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_bookmark_rename_title)
            .setView(input)
            .setPositiveButton(R.string.keypad_bookmark_rename_save) { _, _ ->
                submit()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        input.requestFocus()
        wireDialogTextBox(input, dialog) { submit() }
    }

    private fun openBookmarkedChat(entry: ChatBookmarks.Entry) {
        if (activity.popups.hasOpenPopup()) {
            toast(activity.getString(R.string.keypad_bookmark_popup))
            return
        }
        val webView = activity.webViewOrNull ?: return
        if (entry.url == OfflineRetry.usableChatUrl(webView.url)) {
            toast(activity.getString(R.string.keypad_bookmark_already_here))
            return
        }
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.isEditing();"
        ) { value ->
            if (value == "true") {
                toast(activity.getString(R.string.keypad_bookmark_typing))
            } else {
                commitPending()
                webView.loadUrl(entry.url)
                toast(
                    activity.getString(
                        R.string.keypad_bookmark_opening, entry.title,
                    )
                )
            }
        }
    }

    private fun showRemoveBookmark(entries: List<ChatBookmarks.Entry>) {
        val labels = entries.map { it.title }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_bookmark_remove_title)
            .setItems(labels) { _, which ->
                confirmRemoveBookmark(entries[which])
            }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        applyMenuCursor(dialog, labels, 0)
    }

    private fun confirmRemoveBookmark(entry: ChatBookmarks.Entry) {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_bookmark_remove_title)
            .setMessage(
                activity.getString(
                    R.string.keypad_bookmark_remove_body, entry.title,
                )
            )
            .setPositiveButton(R.string.keypad_bookmark_remove_confirm) { _, _ ->
                saveBookmarkedChats(
                    ChatBookmarks.remove(bookmarkedChats(), entry.url)
                )
                toast(activity.getString(R.string.keypad_bookmark_removed))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        // Cancel starts focused: removing takes a deliberate move.
        dialog.focusNegativeButton()
    }

    /**
     * Copy the highlighted link's address. Links in a reply are
     * Left/Right stops, but Center opens one and a keypad has no
     * long-press copy, so a cited source could not be taken out of
     * the page at all. Acts on the popup while one is open, like
     * the rest of the key layer; the helper only answers for the
     * link the orange cursor is actually on (or inside), never a
     * guess at some other link on the page.
     */
    private fun copyHighlightedLink() {
        withHighlightedLink(R.string.keypad_no_link) { href ->
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("FlipGPT link", href))
            toast(activity.getString(R.string.keypad_link_copied))
        }
    }

    /**
     * Share the highlighted link's address. Copying it only helps
     * inside FlipGPT (Paste into message); sending a cited source
     * to someone meant copying, switching apps, and pasting there.
     * Same highlighted-only rule as copy — never a guess at some
     * other link on the page, and the helper already refuses
     * script/data addresses, so only a real link reaches the
     * share sheet.
     */
    private fun shareHighlightedLink() {
        withHighlightedLink(R.string.keypad_no_link_share) { href ->
            activity.shareText(null, href)
        }
    }

    /**
     * Save the highlighted link's address as a plain-text file in
     * the Download folder. Copying keeps it on the clipboard and
     * sharing hands it to another app right now; this keeps a
     * cited source on the phone for later, without opening it.
     * Same highlighted-only rule as copy and share — never a
     * guess at some other link on the page. The filename carries
     * the address itself (sanitized by [ChatSave]) and a
     * timestamp. Only on this explicit menu choice.
     */
    private fun saveHighlightedLink() {
        withHighlightedLink(R.string.keypad_no_link_save) { href ->
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            activity.downloads.saveTextFile(
                ChatSave.linkFileName(href, stamp), href + "\n"
            )
        }
    }

    /**
     * Print the highlighted link's address (or save it as a PDF
     * from the print screen). Copying keeps it on the clipboard,
     * sharing hands it to another app and saving keeps it as text
     * in Download; this is for paper or a PDF of just that one
     * cited address, without printing the whole message or chat
     * around it. Same highlighted-only rule as copy, share and
     * save — never a guess at some other link on the page, and
     * the helper already refuses script/data addresses. The job
     * name carries the chat title, never the address. Only on
     * this explicit menu choice.
     */
    private fun printHighlightedLink() {
        val title = targetView()?.title
        withHighlightedLink(R.string.keypad_no_link_print) { href ->
            val printManager = activity.getSystemService(
                Context.PRINT_SERVICE
            ) as? PrintManager
            if (printManager == null) {
                toast(
                    activity.getString(R.string.keypad_print_unavailable)
                )
            } else {
                try {
                    val jobName = PrintChat.linkJobName(title)
                    printManager.print(
                        jobName,
                        PrintTextAdapter(jobName, href),
                        PrintAttributes.Builder().build(),
                    )
                } catch (t: Throwable) {
                    toast(
                        activity.getString(
                            R.string.keypad_print_unavailable
                        )
                    )
                }
            }
        }
    }

    /**
     * Open the highlighted link in another app (the phone browser
     * for a web address, mail or dialer for those links). Center
     * follows a link inside FlipGPT's own navigation rules — an
     * address on an allowed host loads in place and takes the chat
     * away with it — so there was no keypad way to hand a cited
     * source to the browser and keep the chat where it is. Same
     * highlighted-only rule as copy, share and save; the helper
     * already refuses script/data addresses, so only a real link
     * reaches the other app.
     */
    private fun openHighlightedLink() {
        withHighlightedLink(R.string.keypad_no_link_open) { href ->
            activity.openInBrowser(href)
        }
    }

    /** Runs [action] with the highlighted link, or toasts [noneRes]. */
    private fun withHighlightedLink(noneRes: Int, action: (String) -> Unit) {
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.highlightedLink();"
        ) { value ->
            val href = parseJsString(value)?.trim()
            if (href.isNullOrEmpty()) {
                toast(activity.getString(noneRes))
            } else {
                action(href)
            }
        }
    }

    /**
     * Read the whole chat aloud from the start — the same
     * conversation Share chat as text and Save chat as text file
     * take, spoken turn by turn ([ReadAloud.chatForSpeech] names
     * who said each message) — so listening back through a chat
     * does not mean choosing Read message aloud again at every
     * turn. A very long chat reads its newest part and says the
     * earlier messages were omitted, like sharing it. Pause,
     * Skip and Stop reading work as for any reading; choosing
     * this while anything is already reading stops it, like the
     * other reads. Only on this explicit menu choice.
     */
    private fun readChat() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.conversationText();") { value ->
            val text = ReadAloud.chatForSpeech(parseJsString(value))
            if (text.isEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_chat_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read a message aloud — the highlighted one when the cursor is
     * on or inside a message, else the newest assistant reply — with
     * the phone's speech
     * voice, or stop if it is already reading. Scrolling a long answer
     * a page at a time on a 480x800 screen is the slow path; listening
     * is the flip-phone one. Markup stripping and chunking are
     * [ReadAloud]; this owns the engine, which initializes async — a
     * reply asked for before it is ready waits, and a phone with no
     * usable voice says so instead of failing silently.
     */
    private fun readMessage() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.messageText();") { value ->
            val text = parsePickedMessage(value)?.second
            if (text.isNullOrEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_reply_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read one section of a reply aloud — the same headed part Copy
     * section takes (highlighted heading, section the cursor sits in,
     * else the section at the reading line, else the newest reply's
     * first section) — so listening to the part that matters does not
     * mean sitting through the whole answer from the top. While
     * anything is already reading, this entry stops it, exactly like
     * Read message aloud; Next/Previous heading picks the section.
     */
    private fun readSection() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.sectionText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_section_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read one list aloud — the same list Copy list takes
     * (highlighted list/message first, else the list on screen, else
     * the newest reply's last) — so steps or a checklist can be
     * followed by ear instead of paging the screen. Step numbers
     * and done/to-do boxes are spoken ([ReadAloud.listForSpeech]);
     * Next/Previous list picks an older one. While anything is
     * already reading, this entry stops it, like the other reads.
     */
    private fun readList() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.listText();") { value ->
            val text = ReadAloud.listForSpeech(parseJsString(value))
            if (text.isEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_list_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read one table aloud — the same table Copy table takes
     * (highlighted message's first, else the table on screen, else
     * the newest reply's last) — so a comparison can be followed by
     * ear instead of column by column on a 480px screen. Each cell
     * is spoken with its column header ([ReadAloud.tableForSpeech]);
     * Next/Previous table picks an older one. While anything is
     * already reading, this entry stops it, like the other reads.
     */
    private fun readTable() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.tableText();") { value ->
            val text = ReadAloud.tableForSpeech(parseJsString(value))
            if (text.isEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_table_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read one quote aloud — the same quoted passage Copy quote
     * takes (highlighted quote/message first, else the quote on
     * screen, else the newest reply's last) — so a cited passage
     * can be heard without sitting through the whole answer.
     * [ReadAloud.quoteForSpeech] frames it as a quote, so the
     * listener can tell the quoted voice from the reply around
     * it; Next/Previous quote picks an older one. While anything
     * is already reading, this entry stops it, like the other
     * reads.
     */
    private fun readQuote() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.quoteText();") { value ->
            val text = ReadAloud.quoteForSpeech(parseJsString(value))
            if (text.isEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_quote_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read one paragraph aloud — the same passage Copy paragraph
     * takes (highlighted paragraph, else the paragraph on screen,
     * else the last one in the newest reply), message prose only —
     * so one passage can be heard without sitting through the
     * whole answer around it. Next/Previous paragraph picks an
     * older one. While anything is already reading, this entry
     * stops it, like the other reads.
     */
    private fun readParagraph() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.paragraphText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_paragraph_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read one formula aloud — the same formula Copy formula
     * takes (the highlighted one, else the one on screen, else
     * the last one in the newest reply) — with the LaTeX source
     * spoken as maths instead of backslashes and braces:
     * [ReadAloud.formulaForSpeech] says fractions, roots, powers
     * and Greek letters the way they are read. While anything is
     * already reading, this entry stops it, like the other reads.
     */
    private fun readFormula() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.formulaText();") { value ->
            val text = ReadAloud.formulaForSpeech(parseJsString(value))
            if (text.isEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_formula_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read just one heading line aloud — the same heading Copy
     * heading takes (highlighted heading, the section the cursor
     * sits in, or a highlighted message's first heading; else the
     * heading at the reading line, the first on screen, then the
     * newest reply's first) — so the title of the section being
     * read can be heard without sitting through the section under
     * it. Next/Previous heading picks an older one. While
     * anything is already reading, this entry stops it, like the
     * other reads.
     */
    private fun readHeading() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.headingText();") { value ->
            val text = parseJsString(value)?.trim()
            if (text.isNullOrBlank() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_heading_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read one code block aloud — the same block Copy code block
     * takes (highlighted message's first, else the block on
     * screen, else the newest reply's last) — so a snippet can be
     * heard without sitting through the whole answer around it.
     * [ReadAloud.codeForSpeech] announces each line with its
     * number and indentation, so the block's shape can be
     * followed by ear; Next/Previous code block picks an older
     * one. While anything is already reading, this entry stops
     * it, like the other reads.
     */
    private fun readCodeBlock() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.codeBlockText();") { value ->
            val text = ReadAloud.codeForSpeech(parseJsString(value))
            if (text.isEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_code_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read where the highlighted link goes aloud. Copy, share and
     * save hand the address to something else, but checking a cited
     * source before Center opens it meant squinting at the address
     * on a 480px screen (or opening it blind). Same highlighted-only
     * rule as copy — never a guess at some other link — and
     * [ReadAloud.linkForSpeech] speaks the site and page path while
     * leaving sign-in details and the query string unspoken, since
     * a voice carries further than a screen. While anything is
     * already reading, this entry stops it, like the other reads.
     */
    private fun readHighlightedLink() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        withHighlightedLink(R.string.keypad_no_link_read) { href ->
            val text = ReadAloud.linkForSpeech(href)
            if (text.isEmpty() || ReadAloud.chunks(text).isEmpty()) {
                toast(activity.getString(R.string.keypad_no_link_read))
            } else {
                speakReply(text)
            }
        }
    }

    /**
     * Read the typed draft aloud. Copy and Cut typed text take a
     * draft out of the box, but proofreading one before sending
     * meant squinting at it a screenful at a time on the 480px
     * display — hearing it back catches the dropped word and the
     * multi-tap letter that landed wrong. Same draftText read Copy
     * uses (field being edited, else the composer, never behind an
     * open page menu or modal, over-long refused whole) and the
     * same hard line: a password box is never read aloud, since a
     * voice carries further than a screen. A pending multi-tap
     * letter is committed first so the last letter is included.
     * While anything is already reading, this entry stops it, like
     * the other reads.
     */
    private fun readTypedText() {
        if (speaking || pausedReading || pendingRead != null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_stopped))
            return
        }
        commitPending()
        val webView = targetView() ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.draftText();"
        ) { value ->
            val raw = parseJsString(value)
            val split = raw?.indexOf('\n') ?: -1
            val header = if (raw != null && split >= 0) {
                raw.substring(0, split)
            } else {
                ""
            }
            when (header) {
                "ok" -> {
                    val text = raw!!.substring(split + 1)
                    if (text.isBlank() ||
                        ReadAloud.chunks(text).isEmpty()
                    ) {
                        toast(
                            activity.getString(
                                R.string.keypad_no_draft_read
                            )
                        )
                    } else {
                        speakReply(text)
                    }
                }
                "menu" -> toast(
                    activity.getString(
                        R.string.keypad_read_draft_menu_open
                    )
                )
                "password" -> toast(
                    activity.getString(
                        R.string.keypad_read_draft_password
                    )
                )
                "long" -> toast(
                    activity.getString(
                        R.string.keypad_read_draft_long
                    )
                )
                else -> toast(
                    activity.getString(R.string.keypad_no_draft_read)
                )
            }
        }
    }

    private fun speakReply(text: String) {
        val engine = tts
        if (engine != null && ttsReady) {
            enqueueSpeech(engine, text)
            return
        }
        pendingRead = text
        if (engine != null) return // init already in flight; it will speak
        tts = TextToSpeech(activity) { status ->
            val created = tts
            val language = if (status == TextToSpeech.SUCCESS && created != null) {
                created.setLanguage(Locale.getDefault())
            } else {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (created == null ||
                language == TextToSpeech.LANG_MISSING_DATA ||
                language == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                speechUnavailable()
            } else {
                created.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            val parsed = ReadAloud.parseUtteranceId(utteranceId)
                                ?: return
                            if (parsed.first == speechGeneration) {
                                speechIndex = parsed.second
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            finishUtterance(utteranceId)
                        }

                        override fun onError(utteranceId: String?) {
                            finishUtterance(utteranceId)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            onError(utteranceId)
                        }
                    }
                )
                ttsReady = true
                val pending = pendingRead
                pendingRead = null
                if (pending != null) enqueueSpeech(created, pending)
            }
        }
    }

    private fun enqueueSpeech(engine: TextToSpeech, text: String) {
        val chunks = ReadAloud.chunks(text)
        if (chunks.isEmpty()) return
        speechChunks = chunks
        enqueueSpeechFrom(
            engine, 0, activity.getString(R.string.keypad_reading)
        )
    }

    /**
     * Queue [speechChunks] from [fromIndex] (0 for a fresh reading,
     * the paused chunk for a resume) under a new generation, so any
     * utterance still flushing from before is recognisably stale.
     */
    private fun enqueueSpeechFrom(
        engine: TextToSpeech,
        fromIndex: Int,
        toastText: String,
    ) {
        if (speechChunks.isEmpty()) return
        val start = ReadAloud.resumeIndex(speechChunks.size, fromIndex)
        // Ask for the sound first: starting over a call (request
        // refused) holds the reading paused at this part instead
        // of talking over it; a delayed grant resumes by itself
        // when the sound frees up (see ReadingFocus).
        val focusResult = requestReadingFocus()
        if (ReadingFocus.startAction(focusResult) ==
            ReadingFocus.StartAction.HOLD_PAUSED
        ) {
            speechIndex = start
            speaking = false
            pausedReading = true
            pausedText = null
            readingPausedByFocus =
                focusResult == ReadingFocus.REQUEST_DELAYED
            readingFocusHeld = readingPausedByFocus
            toast(
                activity.getString(
                    R.string.keypad_reading_held_busy
                )
            )
            return
        }
        readingFocusHeld = true
        readingPausedByFocus = false
        engine.setSpeechRate(
            ReadAloud.rateMultiplier(
                activity.appPrefs.getInt(
                    App.PREF_READING_SPEED,
                    ReadAloud.DEFAULT_RATE_PERCENT,
                )
            )
        )
        engine.setPitch(
            ReadAloud.pitchMultiplier(
                activity.appPrefs.getInt(
                    App.PREF_READING_PITCH,
                    ReadAloud.DEFAULT_PITCH_PERCENT,
                )
            )
        )
        speechGeneration++
        val generation = speechGeneration
        pausedReading = false
        pausedText = null
        speechIndex = start
        speaking = true
        var queued = true
        for (index in start until speechChunks.size) {
            val id = ReadAloud.utteranceId(generation, index)
            lastUtteranceId = id
            val mode = if (index == start) {
                TextToSpeech.QUEUE_FLUSH
            } else {
                TextToSpeech.QUEUE_ADD
            }
            if (engine.speak(speechChunks[index], mode, null, id) ==
                TextToSpeech.ERROR
            ) {
                queued = false
            }
        }
        if (queued) {
            toast(toastText)
        } else {
            speaking = false
            speechChunks = emptyList()
            speechIndex = 0
            abandonReadingFocus()
            toast(activity.getString(R.string.keypad_read_unavailable))
        }
    }

    /** Last chunk of the live reading finished (or failed): done. */
    private fun finishUtterance(utteranceId: String?) {
        val parsed = ReadAloud.parseUtteranceId(utteranceId) ?: return
        if (parsed.first != speechGeneration) return
        if (utteranceId != lastUtteranceId) return
        speaking = false
        speechChunks = emptyList()
        speechIndex = 0
        abandonReadingFocus()
    }

    /**
     * Pause the reading where it is, or resume a paused one. A long
     * answer read aloud is exactly when someone walks in; stopping
     * used to lose the place and the only way back was hearing the
     * whole reply again. The engine has no mid-utterance pause, so
     * resume restarts the chunk that was being spoken. Stop reading
     * (any Read entry while speaking or paused) still ends it.
     */
    private fun pauseOrResumeReading() {
        if (pausedReading) {
            val text = pausedText
            if (text != null) {
                pausedReading = false
                pausedText = null
                speakReply(text)
                return
            }
            val engine = tts
            if (engine == null || !ttsReady || speechChunks.isEmpty()) {
                pausedReading = false
                speechChunks = emptyList()
                speechIndex = 0
                toast(activity.getString(R.string.keypad_no_reading_pause))
                return
            }
            enqueueSpeechFrom(
                engine, speechIndex,
                activity.getString(R.string.keypad_reading_resumed),
            )
            return
        }
        val pending = pendingRead
        if (pending != null) {
            // Asked for before the engine was ready: hold the text
            // itself; resume hands it back to speakReply.
            pendingRead = null
            pausedText = pending
            pausedReading = true
            abandonReadingFocus()
            toast(activity.getString(R.string.keypad_reading_paused))
            return
        }
        if (!speaking || speechChunks.isEmpty()) {
            toast(activity.getString(R.string.keypad_no_reading_pause))
            return
        }
        pauseSpeakingReading()
        abandonReadingFocus()
        toast(activity.getString(R.string.keypad_reading_paused))
    }

    /**
     * Cut the voice but keep the place: invalidate the flushed
     * utterances' callbacks first, so an onDone/onError for the
     * chunk just cut cannot clear the place being kept.
     */
    private fun pauseSpeakingReading() {
        speechGeneration++
        speaking = false
        pausedReading = true
        tts?.stop()
    }

    /** Ask the phone for the sound; returns the grant result. */
    private fun requestReadingFocus(): Int {
        val audio = activity.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager
            ?: return ReadingFocus.REQUEST_GRANTED
        return if (Build.VERSION.SDK_INT >= 26) {
            val request = readingFocusRequest
                ?: AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                ).setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(
                            AudioAttributes.CONTENT_TYPE_SPEECH
                        )
                        .build()
                ).setOnAudioFocusChangeListener(
                    readingFocusListener
                ).build().also { readingFocusRequest = it }
            audio.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(
                readingFocusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
            )
        }
    }

    /**
     * Give the sound back (music may resume) and disarm any
     * auto-resume. A focus-caused pause keeps holding instead,
     * so the gain that ends the interruption still arrives.
     */
    private fun abandonReadingFocus() {
        readingPausedByFocus = false
        if (!readingFocusHeld) return
        readingFocusHeld = false
        val audio = activity.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            readingFocusRequest?.let {
                audio.abandonAudioFocusRequest(it)
            }
        } else {
            @Suppress("DEPRECATION")
            audio.abandonAudioFocus(readingFocusListener)
        }
    }

    /** The sound was taken or returned; see ReadingFocus. */
    private fun onReadingFocusChange(change: Int) {
        when (
            ReadingFocus.changeAction(
                change, speaking, readingPausedByFocus
            )
        ) {
            ReadingFocus.ChangeAction.PAUSE_FOR_NOW -> {
                readingPausedByFocus = true
                pauseSpeakingReading()
                toast(
                    activity.getString(
                        R.string.keypad_reading_paused_other_sound
                    )
                )
            }
            ReadingFocus.ChangeAction.PAUSE_UNTIL_RESUMED -> {
                pauseSpeakingReading()
                abandonReadingFocus()
                toast(
                    activity.getString(
                        R.string.keypad_reading_paused_other_sound
                    )
                )
            }
            ReadingFocus.ChangeAction.RESUME -> {
                readingPausedByFocus = false
                if (pausedReading) pauseOrResumeReading()
            }
            ReadingFocus.ChangeAction.NONE -> Unit
        }
    }

    /**
     * Skip back or forward a part in the reading. Pause holds the
     * place, but a missed sentence meant hearing the whole reply
     * again and a dull stretch meant sitting through it; parts are
     * short (see ReadAloud.MAX_CHUNK) so one step is a useful jump.
     * While paused the place just moves and Resume picks it up;
     * skipping forward from the last part ends the reading.
     */
    private fun skipReading() {
        if (speechChunks.isEmpty()) {
            toast(
                activity.getString(
                    if (pendingRead != null || pausedText != null) {
                        R.string.keypad_reading_not_started
                    } else {
                        R.string.keypad_no_reading_pause
                    }
                )
            )
            return
        }
        val items = arrayOf(
            activity.getString(R.string.keypad_skip_back),
            activity.getString(R.string.keypad_skip_forward),
        )
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_skip_title)
            .setItems(items) { _, which ->
                skipReadingBy(if (which == 0) -1 else 1)
            }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        // Same list manners as the main menu: Up/Down wrap at the
        // ends instead of dead-ending on a two-entry list.
        applyMenuCursor(dialog, items, 0)
    }

    private fun skipReadingBy(delta: Int) {
        if (speechChunks.isEmpty()) {
            toast(activity.getString(R.string.keypad_no_reading_pause))
            return
        }
        val target = ReadAloud.skipIndex(
            speechChunks.size, speechIndex, delta
        )
        if (target == null) {
            stopReading()
            toast(activity.getString(R.string.keypad_reading_skip_end))
            return
        }
        if (pausedReading) {
            speechIndex = target
            toast(
                activity.getString(
                    R.string.keypad_reading_part_paused,
                    target + 1, speechChunks.size,
                )
            )
            return
        }
        val engine = tts
        if (!speaking || engine == null || !ttsReady) {
            toast(activity.getString(R.string.keypad_no_reading_pause))
            return
        }
        enqueueSpeechFrom(
            engine, target,
            activity.getString(
                R.string.keypad_reading_part,
                target + 1, speechChunks.size,
            ),
        )
    }

    private fun speechUnavailable() {
        pendingRead = null
        pausedReading = false
        pausedText = null
        speechChunks = emptyList()
        speechIndex = 0
        speaking = false
        abandonReadingFocus()
        ttsReady = false
        tts?.shutdown()
        tts = null
        toast(activity.getString(R.string.keypad_read_unavailable))
    }

    /** Cut any reading (or queued/paused reading) off; silent when idle. */
    private fun stopReading() {
        abandonReadingFocus()
        pendingRead = null
        pausedReading = false
        pausedText = null
        speechChunks = emptyList()
        speechIndex = 0
        speechGeneration++
        if (speaking) {
            speaking = false
            tts?.stop()
        }
    }

    /** Release the speech engine with the activity. */
    fun shutdown() {
        stopReplyWatch()
        stopReading()
        tts?.shutdown()
        tts = null
        ttsReady = false
    }

    /**
     * Find a word in the page. A long chat has no Ctrl+F and no touch
     * find bar on a keypad, so the menu (or a Search key, where the
     * phone has one) opens this box instead. The dialog closes on
     * Find so the match is not hidden behind it; reopening with the
     * same word steps to the next/previous match (see FindInPage),
     * and the right softkey leaves the highlights up for reading.
     */
    private fun showFindDialog() {
        val webView = targetView() ?: return
        val input = EditText(activity).apply {
            isSingleLine = true
            // The IME's action key means Find next, like Center below.
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            hint = activity.getString(R.string.keypad_find_hint)
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            if (findView === webView) {
                setText(findQuery.orEmpty())
                setSelection(text.length)
            }
        }
        val hasActiveFind = findView === webView && !findQuery.isNullOrEmpty()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_find_title)
            .setView(input)
            .setPositiveButton(R.string.keypad_find_next) { _, _ ->
                runFind(input.text?.toString(), forward = true)
            }
            .setNeutralButton(R.string.keypad_find_previous) { _, _ ->
                runFind(input.text?.toString(), forward = false)
            }
            .setNegativeButton(
                if (hasActiveFind) R.string.keypad_find_clear
                else android.R.string.cancel
            ) { _, _ ->
                if (hasActiveFind) clearFind()
            }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        input.requestFocus()
        // Center (or Enter) in the box is Find next: hunting Down to
        // the button row for the obvious action is wasted presses on
        // a keypad, and a single-line box has no other use for either
        // key. Guarded once-only: an IME can report Enter as both a
        // key and an editor action, and a double submit would step
        // two matches instead of one.
        var findSubmitted = false
        fun submitFind() {
            if (findSubmitted) return
            findSubmitted = true
            dialog.dismiss()
            runFind(input.text?.toString(), forward = true)
        }
        input.setOnEditorActionListener { _, actionId, event ->
            val enterKey = event != null &&
                event.action == KeyEvent.ACTION_DOWN &&
                (event.keyCode == KeyEvent.KEYCODE_ENTER ||
                    event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE || enterKey
            ) {
                submitFind()
                true
            } else {
                false
            }
        }
        wireDialogTextBox(input, dialog) { submitFind() }
    }

    /**
     * Typing in a native dialog box (Find in page, page prompt):
     * Center/Enter submits, and multi-tap feeds the box when it is
     * on, so a dialog box is never less typeable than the page.
     */
    internal fun wireDialogTextBox(
        input: EditText,
        dialog: androidx.appcompat.app.AlertDialog,
        onSubmit: () -> Unit,
    ) {
        // An IME may report Enter as an editor action instead of a
        // key; that submits too (callers guard against double-submit).
        input.setOnEditorActionListener { _, actionId, event ->
            val enterKey = event != null &&
                event.action == KeyEvent.ACTION_DOWN &&
                (event.keyCode == KeyEvent.KEYCODE_ENTER ||
                    event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE || enterKey
            ) {
                onSubmit()
                true
            } else {
                false
            }
        }
        if (multiTapEnabled()) {
            // Multi-tap is on because this phone's IME sends raw digits
            // instead of letters; that IME would do the same in this
            // native box, leaving it untypeable on exactly the phones
            // that need the bridge. Feed the box from the same MultiTap
            // machine as the page, and keep the soft keyboard (touch
            // keys a keypad phone cannot reach) out of the way.
            wireFindMultiTap(input, dialog) { onSubmit() }
        } else {
            input.setOnKeyListener { _, code, event ->
                if (code == KeyEvent.KEYCODE_DPAD_CENTER ||
                    code == KeyEvent.KEYCODE_ENTER ||
                    code == KeyEvent.KEYCODE_NUMPAD_ENTER
                ) {
                    if (event.action == KeyEvent.ACTION_DOWN &&
                        event.repeatCount == 0
                    ) {
                        onSubmit()
                    }
                    true
                } else {
                    false
                }
            }
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE)
                as? InputMethodManager
            imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /**
     * Multi-tap typing for the Find box, mirroring the page bridge:
     * same cycles, same # mode key (starting from the page's current
     * mode, and handing the mode back on dismiss), same commit window.
     * Its pending state is its own, so a half-cycled character in the
     * page is never replaced inside this box or the other way round.
     */
    private fun wireFindMultiTap(
        input: EditText,
        dialog: androidx.appcompat.app.AlertDialog,
        onSubmit: () -> Unit,
    ) {
        val state = MultiTap.State(multiTap.mode)
        val commit = Runnable { MultiTap.commit(state) }
        val dismissWork = dialogDismissWork.getOrPut(dialog) { mutableListOf() }
        dismissWork.add {
            handler.removeCallbacks(commit)
            MultiTap.commit(state)
            multiTap.mode = state.mode
        }
        dialog.setOnDismissListener {
            dialogDismissWork.remove(dialog)?.forEach { it() }
        }
        input.setOnKeyListener { _, code, event ->
            // Center/Enter submits (Find next), same as without
            // multi-tap; the pending character is already in the box,
            // so nothing is lost by not waiting out the cycle window.
            if (code == KeyEvent.KEYCODE_DPAD_CENTER ||
                code == KeyEvent.KEYCODE_ENTER ||
                code == KeyEvent.KEYCODE_NUMPAD_ENTER
            ) {
                if (event.action == KeyEvent.ACTION_DOWN &&
                    event.repeatCount == 0
                ) {
                    handler.removeCallbacks(commit)
                    MultiTap.commit(state)
                    onSubmit()
                }
                return@setOnKeyListener true
            }
            if (event.action != KeyEvent.ACTION_DOWN) {
                return@setOnKeyListener code in TEXT_KEYS
            }
            if (code !in TEXT_KEYS) {
                // Cursor moves and button-hunting end the cycle window,
                // so a later same-key press cannot replace a character
                // somewhere else in the word.
                handler.removeCallbacks(commit)
                MultiTap.commit(state)
                return@setOnKeyListener false
            }
            // Holding a digit must not spray repeats; holding Delete may.
            if (event.repeatCount > 0 && code != KeyEvent.KEYCODE_DEL) {
                return@setOnKeyListener true
            }
            if (code == KeyEvent.KEYCODE_POUND) {
                handler.removeCallbacks(commit)
                val mode = MultiTap.cycleMode(state)
                toast(
                    activity.getString(
                        R.string.keypad_typing_mode, MODE_LABELS[mode]
                    )
                )
                return@setOnKeyListener true
            }
            when (val action = MultiTap.press(
                state, code, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_STAR,
                MULTI_TAP_CYCLES,
            )) {
                is MultiTap.Action.Insert -> {
                    val start = minOf(input.selectionStart, input.selectionEnd)
                        .coerceAtLeast(0)
                    val end = maxOf(input.selectionStart, input.selectionEnd)
                        .coerceAtLeast(start)
                    input.text?.replace(start, end, action.text)
                    input.setSelection(start + action.text.length)
                }
                is MultiTap.Action.ReplaceLast -> {
                    val cursor = input.selectionStart
                    if (cursor > 0 && cursor == input.selectionEnd) {
                        input.text?.replace(cursor - 1, cursor, action.text)
                        input.setSelection(cursor)
                    }
                }
                MultiTap.Action.DeleteBackward -> {
                    val start = minOf(input.selectionStart, input.selectionEnd)
                    val end = maxOf(input.selectionStart, input.selectionEnd)
                    when {
                        start >= 0 && end > start -> {
                            input.text?.delete(start, end)
                            input.setSelection(start)
                        }
                        start > 0 -> {
                            input.text?.delete(start - 1, start)
                            input.setSelection(start - 1)
                        }
                    }
                }
                MultiTap.Action.None -> Unit
            }
            handler.removeCallbacks(commit)
            if (state.pendingKey != -1) {
                handler.postDelayed(commit, MULTI_TAP_WINDOW_MS)
            }
            true
        }
    }

    private fun runFind(rawQuery: String?, forward: Boolean) {
        val webView = targetView() ?: return
        val query = FindInPage.normalize(rawQuery)
        when (FindInPage.action(query, findQuery, findView === webView, forward)) {
            FindInPage.Action.EMPTY ->
                toast(activity.getString(R.string.keypad_find_empty))
            FindInPage.Action.NEW_SEARCH -> {
                // Highlights left in the other view (popup vs main)
                // would confuse the next search there; clear them.
                if (findView !== webView) findView?.clearMatches()
                findQuery = query
                findView = webView
                // findAllAsync highlights every match; one findNext
                // then scrolls to the first (or last) of them. The
                // listener toasts only once counting is done and that
                // first step has landed, so the number is truthful.
                var stepped = false
                webView.setFindListener { ordinal, total, done ->
                    if (!done) return@setFindListener
                    if (total > 0 && !stepped) {
                        stepped = true
                        webView.findNext(forward)
                    } else {
                        toastFindResult(query, ordinal, total)
                    }
                }
                webView.findAllAsync(query)
            }
            FindInPage.Action.NEXT, FindInPage.Action.PREVIOUS -> {
                webView.setFindListener { ordinal, total, done ->
                    if (done) toastFindResult(query, ordinal, total)
                }
                webView.findNext(forward)
            }
        }
    }

    private fun toastFindResult(query: String, ordinal: Int, total: Int) {
        val shown = FindInPage.displayOrdinal(ordinal, total)
        if (shown == null) {
            toast(activity.getString(R.string.keypad_find_none, query))
        } else {
            toast(activity.getString(R.string.keypad_find_match, shown, total, query))
        }
    }

    private fun clearFind() {
        findView?.clearMatches()
        findView?.setFindListener(null)
        findView = null
        findQuery = null
        toast(activity.getString(R.string.keypad_find_cleared))
    }

    /** Image share/save without long-press: focused/largest visible image. */
    private fun imageActionsFromMenu() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.currentImageSrc();") { value ->
            val src = parseJsString(value)
            if (src.isNullOrEmpty()) {
                toast(activity.getString(R.string.keypad_no_image))
            } else {
                imageActions.showDialog(src, webView)
            }
        }
    }

    /**
     * Cycle page text size. Pinch zoom is touch-only, so on the Schok
     * this menu step is the only way to make the page text bigger or
     * smaller. Applies to the main page and any open popup at once and
     * persists across restarts.
     */
    private fun cycleTextSize() {
        val next = TextZoom.next(
            activity.appPrefs.getInt(App.PREF_TEXT_ZOOM, TextZoom.DEFAULT)
        )
        activity.appPrefs.edit().putInt(App.PREF_TEXT_ZOOM, next).apply()
        activity.webViewOrNull?.settings?.textZoom = next
        activity.popups.topPopup()?.settings?.textZoom = next
        toast(activity.getString(R.string.keypad_text_size_set, next))
    }

    /**
     * Cycle whole-page zoom. Text size only grows the words; a wide
     * table or code block needs the page itself shrunk, and small
     * page buttons need it grown — pinch does that on a touchscreen,
     * so the menu steps it here. zoomBy scales the page on screen
     * now (no reload, so no draft or place is lost); setInitialScale
     * carries the remembered level into later page loads and
     * popups. Applies to the main page and any open popup at once.
     */
    private fun cyclePageZoom() {
        val current = PageZoom.sanitize(
            activity.appPrefs.getInt(App.PREF_PAGE_ZOOM, PageZoom.DEFAULT)
        )
        val next = PageZoom.next(current)
        activity.appPrefs.edit().putInt(App.PREF_PAGE_ZOOM, next).apply()
        val density = activity.resources.displayMetrics.density
        for (view in listOfNotNull(
            activity.webViewOrNull,
            activity.popups.topPopup(),
        )) {
            view.setInitialScale(PageZoom.initialScale(next, density))
            view.zoomBy(PageZoom.ratio(current, next))
        }
        toast(activity.getString(R.string.keypad_page_zoom_set, next))
    }

    /** Chosen Up/Down step, as a percent of the visible height. */
    private fun scrollAmountPercent(): Int = ScrollAmount.sanitize(
        activity.appPrefs.getInt(App.PREF_SCROLL_AMOUNT, ScrollAmount.DEFAULT)
    )

    /**
     * Scroll amount: one Up/Down press used to move a fixed 65% of
     * the screen, which loses the place in a dense reply and still
     * takes press after press in a long chat. Cycles 25-100 percent
     * of the visible height, persisted; read on every press, so it
     * applies to the main page and any open popup at once.
     */
    private fun cycleScrollAmount() {
        val next = ScrollAmount.next(scrollAmountPercent())
        activity.appPrefs.edit().putInt(App.PREF_SCROLL_AMOUNT, next).apply()
        toast(activity.getString(R.string.keypad_scroll_amount_set, next))
    }

    private fun volumeScrollEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_VOLUME_SCROLL, false)

    /**
     * Volume keys scroll: the side rocker is the easiest reading
     * control on a flip phone, but it is also the only volume
     * control, so it stays opt-in. It lived only in Settings while
     * every sibling reading choice (Scroll amount, text size) is in
     * this menu; the menu toggle writes the same preference the
     * Settings switch reads, so the two never disagree. While Read
     * aloud speaks the keys stay volume either way (see handle()).
     */
    private fun toggleVolumeScroll() {
        val next = !volumeScrollEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_VOLUME_SCROLL, next).apply()
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_volume_scroll_on_set
                } else {
                    R.string.keypad_volume_scroll_off_set
                }
            )
        )
    }

    /**
     * Multi-tap typing: whether number keys give letters or raw
     * digits is the first thing to check when typing looks wrong,
     * yet the switch lived only in Settings, away from the chat
     * where the problem shows. The menu toggle writes the same
     * preference the Settings switch reads, so the two never
     * disagree, and it is read on every key press, so it applies
     * at once in the message box and the Find box. Any pending
     * multi-tap cycle is committed first: the character is already
     * in the page, and a stale pending key must not replace it
     * after the mode is switched off and back on.
     */
    private fun toggleMultiTap() {
        commitPending()
        val next = !multiTapEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_MULTITAP, next).apply()
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_multitap_on_set
                } else {
                    R.string.keypad_multitap_off_set
                }
            )
        )
    }

    private fun reopenLastChatEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_REOPEN_LAST_CHAT, true)

    /**
     * Reopen last chat: whether a fresh launch returns to the chat
     * that was left lived only in Settings, yet it is the choice to
     * flip before handing the phone over or starting clean. The
     * menu toggle writes the same preference the Settings switch
     * reads. Turning it off forgets the stored address, exactly as
     * the switch does, so nothing is kept after opting out.
     * Turning it back on remembers the chat on screen right away
     * (a real chat address only, via LastChat), so closing the app
     * without navigating anywhere still reopens this chat instead
     * of waiting for the next page load to store it.
     */
    private fun toggleReopenLastChat() {
        val next = !reopenLastChatEnabled()
        activity.appPrefs.edit().apply {
            putBoolean(App.PREF_REOPEN_LAST_CHAT, next)
            if (!next) {
                remove(App.PREF_LAST_CHAT)
            } else {
                LastChat.remembered(activity.webViewOrNull?.url)?.let {
                    putString(App.PREF_LAST_CHAT, it)
                }
            }
        }.apply()
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_reopen_last_on_set
                } else {
                    R.string.keypad_reopen_last_off_set
                }
            )
        )
    }

    private fun loadingProgressEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_LOADING_PROGRESS, false)

    /**
     * Loading progress bar: whether a bar shows how far a page
     * load has got lived only in Settings, yet on a slow
     * connection it is the difference between waiting on a load
     * and wondering whether anything is happening. The menu
     * toggle writes the same preference the Settings switch
     * reads, so the two never disagree. LoadingScreen re-reads
     * it whenever the loading overlay appears, so the choice
     * applies on the next load with no restart.
     */
    private fun toggleLoadingProgress() {
        val next = !loadingProgressEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_LOADING_PROGRESS, next).apply()
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_loading_progress_on_set
                } else {
                    R.string.keypad_loading_progress_off_set
                }
            )
        )
    }

    private fun webViewOptimizeEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_WEBVIEW_OPTIMIZE, false)

    /**
     * Optimize WebView: the last Settings switch with no menu
     * entry, so flipping it meant leaving the chat for Settings.
     * The menu toggle writes the same preference the Settings
     * switch reads, so the two never disagree. Unlike its
     * neighbours it cannot apply at once: App installs the
     * optimize hook only while the process starts, before any
     * WebView exists, so the toast says it takes effect the next
     * time FlipGPT starts (Restart FlipGPT in this menu, or
     * Settings, Apply & restart, does it now).
     */
    private fun toggleWebViewOptimize() {
        val next = !webViewOptimizeEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_WEBVIEW_OPTIMIZE, next).apply()
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_webview_optimize_on_set
                } else {
                    R.string.keypad_webview_optimize_off_set
                }
            )
        )
    }

    private fun loadImagesEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_LOAD_IMAGES, true)

    /**
     * Load page images: every picture in a reply costs data and
     * waiting on a keypad phone, yet there was no way to ask for
     * text only. Off blocks image loading on the main page and
     * any open popup (popups copy it at creation); pictures
     * already on screen stay until the next load, so toggling
     * never reloads under a draft or a generating reply -- the
     * toast says Reload page applies it here. On by default.
     */
    private fun toggleLoadImages() {
        val next = !loadImagesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_LOAD_IMAGES, next).apply()
        activity.webViewOrNull?.settings?.apply {
            loadsImagesAutomatically = next
            blockNetworkImage = !next
        }
        activity.popups.topPopup()?.settings?.apply {
            loadsImagesAutomatically = next
            blockNetworkImage = !next
        }
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_load_images_on_set
                } else {
                    R.string.keypad_load_images_off_set
                }
            )
        )
    }

    private fun mediaAutoplayEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_MEDIA_AUTOPLAY, true)

    /**
     * Page media plays by itself: the WebView let sound and
     * video start with no press at all, so a page could make
     * noise (and spend data) unasked on a phone with no touch
     * to stop it quickly. Off asks media to wait for a press,
     * on the main page and any open popup (popups copy it at
     * creation); media already playing is left alone, so
     * toggling never cuts a voice reply mid-sentence. On by
     * default, as before, so page voice just works.
     */
    private fun toggleMediaAutoplay() {
        val next = !mediaAutoplayEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_MEDIA_AUTOPLAY, next).apply()
        activity.webViewOrNull?.settings?.mediaPlaybackRequiresUserGesture =
            !next
        activity.popups.topPopup()?.settings?.mediaPlaybackRequiresUserGesture =
            !next
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_media_autoplay_on_set
                } else {
                    R.string.keypad_media_autoplay_off_set
                }
            )
        )
    }

    private fun savedCopiesFirstEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_SAVED_COPIES_FIRST, false)

    /**
     * Use saved page copies first: on a slow or metered
     * connection the page files (scripts, styles) are fetched
     * fresh again and again, yet the WebView already holds
     * saved copies of them. On serves those copies even past
     * their freshness date and fetches only what was never
     * saved, on the main page and any open popup (popups copy
     * it at creation); chat messages themselves still come
     * from the account. The page on screen is left alone, so
     * toggling never reloads under a draft or a generating
     * reply -- the toast says Reload page applies it here,
     * and turning it off plus Clear page cache is the way
     * out if the page ever looks old. Off by default.
     */
    private fun toggleSavedCopiesFirst() {
        val next = !savedCopiesFirstEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SAVED_COPIES_FIRST, next).apply()
        val mode = if (next) {
            WebSettings.LOAD_CACHE_ELSE_NETWORK
        } else {
            WebSettings.LOAD_DEFAULT
        }
        activity.webViewOrNull?.settings?.cacheMode = mode
        activity.popups.topPopup()?.settings?.cacheMode = mode
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_saved_copies_on_set
                } else {
                    R.string.keypad_saved_copies_off_set
                }
            )
        )
    }

    private fun desktopSiteEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_DESKTOP_SITE, false)

    /**
     * Desktop site: the phone layout is what the keypad layer is
     * tuned for, but it sometimes hides a control the desktop
     * layout shows. On swaps the user agent for a desktop Chrome
     * token on the main page and any open popup (popups copy it
     * at creation, launch applies the remembered choice). The
     * page on screen is left alone, so toggling never reloads
     * under a draft or a generating reply -- the toast says
     * Reload page applies it here. Off by default; desktop pages
     * are wide and small on this screen, so it is an escape
     * hatch, not a home.
     */
    private fun toggleDesktopSite() {
        val next = !desktopSiteEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_DESKTOP_SITE, next).apply()
        val agent = SiteConfig.userAgent(next)
        activity.webViewOrNull?.settings?.userAgentString = agent
        activity.popups.topPopup()?.settings?.userAgentString = agent
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_desktop_site_on_set
                } else {
                    R.string.keypad_desktop_site_off_set
                }
            )
        )
    }

    /**
     * Hide status bar: the clock/battery strip costs a line or two
     * of every screenful on the 480x800 display. On hides it while
     * FlipGPT is in front (MainActivity holds the window flag and
     * applies the remembered choice at launch); the left-softkey
     * menu still opens, so it can always be turned back off. Off
     * by default -- the clock and battery are worth seeing until
     * reading room matters more.
     */
    private fun toggleHideStatusBar() {
        val next = !activity.hideStatusBarEnabled()
        activity.setHideStatusBar(next)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_hide_status_bar_on_set
                } else {
                    R.string.keypad_hide_status_bar_off_set
                }
            )
        )
    }

    /**
     * Lock screen upright: a rotated page leaves the chat sideways
     * while the D-pad stays put, so Up stops meaning up. On keeps
     * FlipGPT portrait (MainActivity holds the orientation and
     * applies the remembered choice at launch); choosing it again
     * lets the screen follow the phone. Off by default, matching
     * how the app behaved before the toggle existed.
     */
    private fun toggleLockUpright() {
        val next = !activity.lockUprightEnabled()
        activity.setLockUpright(next)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_lock_upright_on_set
                } else {
                    R.string.keypad_lock_upright_off_set
                }
            )
        )
    }

    /**
     * Hide page scroll bars: they overlay the edge of the
     * narrow screen, covering line ends, and cannot be dragged
     * without touch. On hides them on the main page and any
     * open popup at once (MainActivity holds the choice and
     * applies it at launch; popups copy it at creation);
     * choosing it again brings them back. Off by default.
     * Scrolling itself is unchanged -- D-pad Up/Down still
     * moves the page, and Where am I still says the position.
     */
    private fun toggleHideScrollBars() {
        val next = !activity.hideScrollBarsEnabled()
        activity.setHideScrollBars(next)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_hide_scroll_bars_on_set
                } else {
                    R.string.keypad_hide_scroll_bars_off_set
                }
            )
        )
    }

    /**
     * Restart FlipGPT: Apply & restart was the last Settings
     * action with no menu entry, yet a restart is exactly what
     * the Optimize WebView toggle above Settings in this menu
     * needs before it takes effect, and the fix to try when the
     * page wedges. Asks first with Cancel focused and the right
     * softkey backing out, so Center by reflex restarts nothing
     * and a draft is never dropped by a stray press; confirming
     * restarts the same way the Settings button does (fresh
     * process, reopening the last chat when that is on).
     */
    private fun confirmRestart() {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_restart_title)
            .setMessage(R.string.keypad_restart_body)
            .setPositiveButton(R.string.keypad_restart_confirm) { _, _ ->
                activity.restartApp()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        dialog.focusNegativeButton()
    }

    /**
     * Clear page cache: Reload and Restart both keep the
     * WebView's saved copies of page files, so a stale or
     * half-broken page can come straight back — and the
     * touchscreen way out (Android Settings, Apps, Storage,
     * Clear cache) is no keypad path at all. This throws the
     * saved copies away and reloads, so the page is fetched
     * fresh. Cookies and site storage are untouched, so the
     * sign-in, chats and settings stay. Asks first with Cancel
     * focused (the reload drops a paused draft and interrupts
     * a generating reply, and the first load can be slower),
     * and refuses while typing, like Forward.
     */
    private fun confirmClearPageCache() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.isEditing();") { value ->
            if (value == "true") {
                toast(activity.getString(R.string.keypad_clear_cache_typing))
            } else {
                val dialog = MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.keypad_clear_cache_title)
                    .setMessage(R.string.keypad_clear_cache_body)
                    .setPositiveButton(R.string.keypad_clear_cache_confirm) { _, _ ->
                        commitPending()
                        webView.clearCache(true)
                        webView.reload()
                        toast(activity.getString(R.string.keypad_clear_cache_done))
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .create()
                dialog.rightSoftkeyIsBack()
                dialog.show()
                dialog.focusNegativeButton()
            }
        }
    }

    /**
     * Forget browsing history: the right softkey walks the
     * WebView's back trail, so every chat visited this session
     * stays one Back press away from whoever holds the phone —
     * and there was no keypad way to drop that trail short of
     * closing the app. This clears the back/forward list of the
     * main page and of any open popup; the page on screen stays
     * open and nothing is reloaded, so a draft and a generating
     * reply are untouched. Cookies and site storage are not
     * touched either: sign-in, chats, bookmarks and settings
     * stay, and nothing is deleted from the account. Asks first
     * with Cancel focused, since the trail cannot be got back.
     */
    private fun confirmClearHistory() {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_clear_history_title)
            .setMessage(R.string.keypad_clear_history_body)
            .setPositiveButton(R.string.keypad_clear_history_confirm) { _, _ ->
                activity.webViewOrNull?.clearHistory()
                activity.popups.topPopup()?.clearHistory()
                toast(activity.getString(R.string.keypad_clear_history_done))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        dialog.focusNegativeButton()
    }

    /**
     * Sign out on this phone: the page's own sign-out sits in the
     * account menu, which needs the drawer and the profile control
     * to step through — and it is no help at all when the session
     * itself is wedged, or when the phone is about to change hands.
     * This removes every cookie and all site storage locally, so
     * the next page load starts signed out, and forgets the
     * reopen-last-chat address. Nothing is deleted from the
     * account: chats stay there for the next sign-in, and
     * FlipGPT's own settings, bookmarks and kept draft stay on the
     * phone. Asks first with Cancel focused — signing back in on a
     * keypad is real work — and refuses while typing, like Clear
     * page cache. Any open popup (a sign-in chain) is closed, the
     * Back trail is dropped once the signed-out page lands (see
     * MainActivity.clearHistoryWhenSignOutPageFinishes), and a
     * generating reply or paused draft is not kept.
     */
    private fun confirmSignOut() {
        val webView = targetView() ?: return
        webView.evaluateJavascript(helperJs() + "\nwindow.__flipgpt.isEditing();") { value ->
            if (value == "true") {
                toast(activity.getString(R.string.keypad_sign_out_typing))
            } else {
                val dialog = MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.keypad_sign_out_title)
                    .setMessage(R.string.keypad_sign_out_body)
                    .setPositiveButton(R.string.keypad_sign_out_confirm) { _, _ ->
                        commitPending()
                        while (activity.popups.closeTop()) {
                            // Close every popup, not just the top one.
                        }
                        val main = activity.webViewOrNull
                        if (main != null) {
                            main.stopLoading()
                            activity.preserveLastChatOnHome = false
                            activity.appPrefs.edit()
                                .remove(App.PREF_LAST_CHAT)
                                .apply()
                            WebStorage.getInstance().deleteAllData()
                            CookieManager.getInstance().removeAllCookies {
                                CookieManager.getInstance().flush()
                                main.post {
                                    activity.clearHistoryWhenSignOutPageFinishes = true
                                    main.clearHistory()
                                    main.loadSiteUrl(SiteConfig.HOME_URL)
                                    toast(
                                        activity.getString(
                                            R.string.keypad_sign_out_done
                                        )
                                    )
                                }
                            }
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .create()
                dialog.rightSoftkeyIsBack()
                dialog.show()
                dialog.focusNegativeButton()
            }
        }
    }

    /**
     * Reading speed: the phone voice at its default pace is too fast
     * for code and tables and too slow for a long prose answer, and
     * there is no slider to drag on a keypad. Cycles 75-150 percent,
     * persisted; applied when speech is queued, so a change made
     * mid-read takes effect from the next read.
     */
    private fun cycleReadingSpeed() {
        val next = ReadAloud.nextRatePercent(
            activity.appPrefs.getInt(
                App.PREF_READING_SPEED,
                ReadAloud.DEFAULT_RATE_PERCENT,
            )
        )
        activity.appPrefs.edit().putInt(App.PREF_READING_SPEED, next).apply()
        toast(activity.getString(R.string.keypad_reading_speed_set, next))
    }

    /**
     * Reading pitch: the phone voice at its default pitch can be
     * hard to follow on a small speaker, and there is no slider to
     * drag on a keypad. Cycles 75-130 percent, persisted; applied
     * when speech is queued, so a change made mid-read takes
     * effect from the next read.
     */
    private fun cycleReadingPitch() {
        val next = ReadAloud.nextPitchPercent(
            activity.appPrefs.getInt(
                App.PREF_READING_PITCH,
                ReadAloud.DEFAULT_PITCH_PERCENT,
            )
        )
        activity.appPrefs.edit().putInt(App.PREF_READING_PITCH, next).apply()
        toast(activity.getString(R.string.keypad_reading_pitch_set, next))
    }

    /**
     * Keep screen on: reading a long answer (or listening to it) on
     * a keypad phone means no touch to stop the sleep timer dimming
     * the screen mid-reply. Persisted, applied to the window at
     * once, and only while FlipGPT is in front.
     */
    private fun toggleKeepScreenOn() {
        val next = !activity.keepScreenOnEnabled()
        activity.setKeepScreenOn(next)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_keep_screen_on_set
                } else {
                    R.string.keypad_keep_screen_off_set
                }
            )
        )
    }

    /**
     * Screen brightness: the phone slider is a touch control, so
     * this menu step cycles a window-only override (phone setting,
     * then 25-100 percent) for night reading or bright light.
     * Persisted, applied at once and on launch, and only while
     * FlipGPT is in front — the phone setting itself never moves.
     */
    private fun cycleScreenBrightness() {
        val next = ScreenBrightness.next(activity.screenBrightnessLevel())
        activity.setScreenBrightness(next)
        toast(
            if (next == ScreenBrightness.DEFAULT) {
                activity.getString(R.string.keypad_brightness_phone_set)
            } else {
                activity.getString(R.string.keypad_brightness_set, next)
            }
        )
    }

    private fun buzzOnReplyEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_BUZZ_ON_REPLY, true)

    /**
     * Buzz when a reply finishes: a long answer landing while the
     * phone sits nearby (or while listening) should announce itself
     * — there is no touch to keep checking with. On by default,
     * persisted, and only while FlipGPT is in front.
     */
    private fun toggleBuzzOnReply() {
        val next = !buzzOnReplyEnabled()
        activity.appPrefs.edit().putBoolean(App.PREF_BUZZ_ON_REPLY, next).apply()
        // The watch also serves auto-read; only a reply nobody is
        // waiting on stops being tracked.
        if (!next && !autoReadReplyEnabled()) {
            replyWatchState = ReplyWatch.State()
        }
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_buzz_on_set
                } else {
                    R.string.keypad_buzz_off_set
                }
            )
        )
    }

    private fun autoReadReplyEnabled(): Boolean =
        activity.appPrefs.getBoolean(App.PREF_AUTO_READ_REPLY, false)

    /**
     * Read replies aloud automatically: listening to an answer meant
     * waiting for the buzz, opening the menu, and choosing Read
     * message aloud — on a phone with no touch to check with, the
     * reply can simply start speaking when it lands. Off by default
     * (a phone that starts talking unasked is a surprise), persisted,
     * and only while FlipGPT is in front. Turning it off mid-read
     * does not cut the current reading; Stop reading does that.
     */
    private fun toggleAutoReadReply() {
        val next = !autoReadReplyEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_AUTO_READ_REPLY, next).apply()
        if (!next && !buzzOnReplyEnabled()) {
            replyWatchState = ReplyWatch.State()
        }
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_auto_read_on_set
                } else {
                    R.string.keypad_auto_read_off_set
                }
            )
        )
    }

    /**
     * Highlight size: the 3px orange outline can be hard to pick out
     * on the small Schok screen, especially over busy replies. Big
     * makes it 6px with a wider offset. Persisted; helperJs()
     * reapplies it on every key action, and this applies it to the
     * main page and any open popup right away so the change is
     * visible as soon as the menu closes.
     */
    private fun toggleBigHighlight() {
        val next = !bigHighlightEnabled()
        activity.appPrefs.edit().putBoolean(App.PREF_BIG_HIGHLIGHT, next).apply()
        // helperJs() alone ends in setHighlightStyle, which restyles a
        // cursor already on screen without moving it or touching
        // typing focus.
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_highlight_big_set
                } else {
                    R.string.keypad_highlight_normal_set
                }
            )
        )
    }

    /**
     * Highlight color: orange vanishes over orange-tinted pictures
     * and some eyes pick it out poorly, so the menu cycles orange,
     * pink, green and purple. Persisted; applied to the main page
     * and any open popup right away, and helperJs() reapplies it
     * on every key action so reloads and popups keep it. The
     * one-highlight rule is unchanged: this is still the stepping
     * cursor, never the page's own typing ring.
     */
    private fun cycleHighlightColor() {
        val next = HighlightColor.next(highlightColor().index)
        activity.appPrefs.edit()
            .putInt(App.PREF_HIGHLIGHT_COLOR, next.index).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                R.string.keypad_highlight_color_set,
                highlightColorName(next),
            )
        )
    }

    /**
     * Calm page motion: the page slides drawers, fades menus and
     * smooth-scrolls jumps, so on the small screen the highlight
     * can land while everything under it is still moving — and a
     * low-end phone spends its strength animating instead of
     * answering keys. On stills page animation and transitions
     * (near-instant, so page code waiting for an animation to end
     * still hears it end) and makes jumps land at once. Off by
     * default, persisted; helperJs() reapplies it on every key
     * action, and this applies it to the main page and any open
     * popup right away. A reply still streams in as it is written;
     * only the decoration stops moving.
     */
    private fun toggleCalmMotion() {
        val next = !calmMotionEnabled()
        activity.appPrefs.edit().putBoolean(App.PREF_CALM_MOTION, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_calm_motion_on_set
                } else {
                    R.string.keypad_calm_motion_off_set
                }
            )
        )
    }

    /**
     * Roomy line spacing: message lines sit close together, and on
     * the narrow screen a long reply is a wall of text that is easy
     * to lose your place in while paging by keypress. Choosing this
     * spreads message paragraphs, list items and quotes to 160%,
     * then 190%, then back to the page spacing. Code blocks keep
     * their own spacing (they are not in the style rule), buttons
     * and menus are untouched, and helperJs() reapplies the choice
     * on every key action so reloads and popups keep it.
     */
    private fun cycleLineSpacing() {
        val next = LineSpacing.next(lineSpacing())
        activity.appPrefs.edit().putInt(App.PREF_LINE_SPACING, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            if (next == LineSpacing.DEFAULT) {
                activity.getString(R.string.keypad_line_spacing_page_set)
            } else {
                activity.getString(R.string.keypad_line_spacing_set, next)
            }
        )
    }

    /**
     * Underline links in messages: a cited source can differ from
     * the surrounding words by colour alone, which is easy to miss
     * on the small screen (and impossible for some eyes), so the
     * menu underlines every link inside a message. Drawer and menu
     * links keep their page look — only message links are ruled.
     * Off by default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and any open
     * popup right away.
     */
    private fun toggleUnderlineLinks() {
        val next = !underlineLinksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_UNDERLINE_LINKS, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_underline_links_on_set
                } else {
                    R.string.keypad_underline_links_off_set
                }
            )
        )
    }

    /**
     * Wrap code lines: a long line in a code block runs off the
     * 480-wide screen, and sideways scrolling is a touch gesture
     * this phone does not have — the end of the line is simply
     * unreachable. On folds long lines inside message code blocks
     * (indentation kept, copied code unchanged); off restores the
     * page layout. Off by default, persisted; helperJs() reapplies
     * it on every key action, and this applies it to the main page
     * and any open popup right away.
     */
    private fun toggleWrapCodeLines() {
        val next = !wrapCodeLinesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_WRAP_CODE_LINES, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_wrap_code_on_set
                } else {
                    R.string.keypad_wrap_code_off_set
                }
            )
        )
    }

    /**
     * Bold message text: reply words are drawn thin, and making
     * them bigger with Text size also means more paging through
     * every answer. On draws message paragraphs, list items,
     * quotes and table cells semibold at the same size, so the
     * words stand out without the chat getting longer. Headings
     * keep their own weight, code blocks and buttons are
     * untouched. Off by default, persisted; helperJs() reapplies
     * it on every key action, and this applies it to the main
     * page and any open popup right away.
     */
    private fun toggleBoldMessageText() {
        val next = !boldMessageTextEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BOLD_MESSAGE_TEXT, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bold_text_on_set
                } else {
                    R.string.keypad_bold_text_off_set
                }
            )
        )
    }

    /**
     * Fit tables to screen: a wide table runs off the 480-wide
     * screen and sideways scrolling is a touch gesture this phone
     * does not have, so the right-hand columns are simply
     * unreachable. On squeezes message tables to the screen width
     * and folds long cell words instead; off restores the page
     * layout. Copying a table still takes the original text.
     * Off by default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and any
     * open popup right away.
     */
    private fun toggleFitTables() {
        val next = !fitTablesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_FIT_TABLES, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_fit_tables_on_set
                } else {
                    R.string.keypad_fit_tables_off_set
                }
            )
        )
    }

    /**
     * Fit pictures to screen: a wide picture, video or embed in a
     * reply runs off the 480-wide screen and sideways scrolling
     * is a touch gesture this phone does not have, so its right
     * side is simply unreachable. On caps message media at the
     * screen width, keeping its shape; off restores the page
     * layout. Saving or sharing a picture still takes the
     * original file. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies it to
     * the main page and any open popup right away.
     */
    private fun toggleFitPictures() {
        val next = !fitPicturesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_FIT_PICTURES, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_fit_pictures_on_set
                } else {
                    R.string.keypad_fit_pictures_off_set
                }
            )
        )
    }

    /**
     * Space paragraphs apart: message paragraphs and headings sit
     * close together, so paging a long reply by keypress it is
     * easy to lose which block you were reading. On puts clear
     * air above and below message paragraphs, list items and
     * quotes, and more above headings, so each block stands on
     * its own; code blocks keep their own spacing. Off by
     * default, persisted; helperJs() reapplies it on every key
     * action, and this applies it to the main page and any open
     * popup right away.
     */
    private fun toggleSpaceParagraphs() {
        val next = !spaceParagraphsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SPACE_PARAGRAPHS, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_space_paragraphs_on_set
                } else {
                    R.string.keypad_space_paragraphs_off_set
                }
            )
        )
    }

    /**
     * Outline each message: on the narrow screen one turn runs
     * into the next, so paging a long thread it is easy to lose
     * where your message ended and the reply began. On draws a
     * quiet line around every message; the orange keypad cursor
     * still wins on the message it sits on. Off by default,
     * persisted; helperJs() reapplies it on every key action,
     * and this applies it to the main page and any open popup
     * right away.
     */
    private fun toggleOutlineMessages() {
        val next = !outlineMessagesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_OUTLINE_MESSAGES, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_outline_messages_on_set
                } else {
                    R.string.keypad_outline_messages_off_set
                }
            )
        )
    }

    /**
     * Bigger code text: code in a reply is drawn smaller than the
     * words around it, and on the narrow screen that is the hardest
     * text in the chat to read. On grows message code blocks only,
     * leaving prose at its size; copying a block still takes the
     * original text. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies it to the
     * main page and any open popup right away.
     */
    private fun toggleBiggerCodeText() {
        val next = !biggerCodeTextEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BIGGER_CODE_TEXT, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bigger_code_on_set
                } else {
                    R.string.keypad_bigger_code_off_set
                }
            )
        )
    }

    /**
     * Widen messages to screen: the page keeps each turn in a
     * centred column with wide side margins, wasting much of the
     * 480-wide screen and adding paging to every reply. On lets
     * messages use the full width with a slim edge; copying and
     * saving still take the original text. Off by default,
     * persisted; helperJs() reapplies it on every key action,
     * and this applies it to the main page and any open popup
     * right away.
     */
    private fun toggleWidenMessages() {
        val next = !widenMessagesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_WIDEN_MESSAGES, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_widen_messages_on_set
                } else {
                    R.string.keypad_widen_messages_off_set
                }
            )
        )
    }

    /**
     * Fold long words in messages: a long link, hash or other
     * unbroken word in a reply runs off the 480-wide screen, and
     * sideways scrolling is a touch gesture this phone does not
     * have, so its end was simply unreachable. On folds such
     * words at the screen edge in message prose; code blocks keep
     * their own wrap choice and copying still takes the original
     * text. Off by default, persisted; helperJs() reapplies it
     * on every key action, and this applies it to the main page
     * and any open popup right away.
     */
    private fun toggleFoldLongWords() {
        val next = !foldLongWordsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_FOLD_LONG_WORDS, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_fold_words_on_set
                } else {
                    R.string.keypad_fold_words_off_set
                }
            )
        )
    }

    /**
     * Hide page header: the sticky header (model switcher, chat
     * buttons) takes a strip of every screenful on the 480x800
     * Schok, and the left-softkey menu already carries those
     * actions (Choose model, Chat list, This chat options), so
     * hiding it gives reading the full height. Off by default,
     * persisted; helperJs() reapplies it on every key action,
     * and this applies it to the main page and any open popup
     * right away. Choosing it again brings the header back.
     */
    private fun toggleHidePageHeader() {
        val next = !hidePageHeaderEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_HIDE_PAGE_HEADER, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_hide_header_on_set
                } else {
                    R.string.keypad_hide_header_off_set
                }
            )
        )
    }

    /**
     * Dim pictures in messages: a bright picture or video in a
     * reply glares on the 480x800 screen at night, and dimming
     * the whole screen also dims the words. This dims message
     * media only. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies it to
     * the main page and any open popup right away. Choosing it
     * again brings full brightness back; saving a picture
     * still takes the original file.
     */
    private fun toggleDimPictures() {
        val next = !dimPicturesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_DIM_PICTURES, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_dim_pictures_on_set
                } else {
                    R.string.keypad_dim_pictures_off_set
                }
            )
        )
    }

    /**
     * Shade replies in chat: on the narrow screen a long thread
     * is one run of text, and whose turn a block belongs to is
     * easy to lose while paging. On gives assistant replies a
     * light tint behind them so they stand apart from your own
     * messages; your messages and the orange highlight keep
     * their look. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies it to
     * the main page and any open popup right away.
     */
    private fun toggleShadeReplies() {
        val next = !shadeRepliesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SHADE_REPLIES, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_shade_replies_on_set
                } else {
                    R.string.keypad_shade_replies_off_set
                }
            )
        )
    }

    /**
     * Bigger headings in messages: headings in a reply are barely
     * larger than the words around them on the 480x800 screen, so
     * scanning a long answer by its headings while paging is hard.
     * On grows message headings only; body text and code keep
     * their size. Off by default, persisted; helperJs() reapplies
     * it on every key action, and this applies it to the main page
     * and any open popup right away.
     */
    private fun toggleBiggerHeadings() {
        val next = !biggerHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BIGGER_HEADINGS, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bigger_headings_on_set
                } else {
                    R.string.keypad_bigger_headings_off_set
                }
            )
        )
    }

    /**
     * Shade table headings in messages: a table in a reply can
     * be hard to follow on the narrow screen when its heading
     * row looks like every other row, so which column a value
     * sits under gets lost while paging. On shades and bolds
     * message table headings only; body cells keep their look.
     * Off by default, persisted; helperJs() reapplies it on
     * every key action, and this applies it to the main page
     * and any open popup right away.
     */
    private fun toggleShadeTableHeadings() {
        val next = !shadeTableHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SHADE_TABLE_HEADINGS, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_shade_table_headings_on_set
                } else {
                    R.string.keypad_shade_table_headings_off_set
                }
            )
        )
    }

    /**
     * Stripe table rows in messages: following one row of a
     * table across the 480-wide screen is easy to lose when
     * every row looks the same. On tints every second body
     * row of tables in messages; the heading row keeps its
     * own look (see Shade table headings). Off by default,
     * persisted; helperJs() reapplies it on every key action,
     * and this applies it to the main page and any open popup
     * right away.
     */
    private fun toggleStripeTableRows() {
        val next = !stripeTableRowsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_STRIPE_TABLE_ROWS, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_stripe_table_rows_on_set
                } else {
                    R.string.keypad_stripe_table_rows_off_set
                }
            )
        )
    }

    /**
     * Keep table headings in view: paging down a long table
     * in a reply leaves its heading row screens above, so
     * which column a value sits under is guesswork. On pins
     * the heading row to the top of the table while it
     * scrolls under it. Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     */
    private fun toggleStickyTableHeadings() {
        val next = !stickyTableHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_STICKY_TABLE_HEADINGS, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_sticky_table_headings_on_set
                } else {
                    R.string.keypad_sticky_table_headings_off_set
                }
            )
        )
    }

    /**
     * Show table grid lines: table cells in a reply often sit
     * with no visible edges, so on the narrow screen it is hard
     * to tell which column a value belongs to. On draws a quiet
     * line around every heading and body cell. Off by default,
     * persisted; helperJs() reapplies it on every key action,
     * and this applies it to the main page and any open popup now.
     */
    private fun toggleTableGridLines() {
        val next = !tableGridLinesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_TABLE_GRID_LINES, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_table_grid_lines_on_set
                } else {
                    R.string.keypad_table_grid_lines_off_set
                }
            )
        )
    }

    /**
     * Pad table cells: values in a reply table can sit tight
     * against the cell edges (and each other), so on the narrow
     * screen one column runs into the next. On gives every
     * heading and body cell breathing room. Off by default,
     * persisted; helperJs() reapplies it on every key action,
     * and this applies it to the main page and any open popup now.
     */
    private fun togglePadTableCells() {
        val next = !padTableCellsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_PAD_TABLE_CELLS, next).apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_pad_table_cells_on_set
                } else {
                    R.string.keypad_pad_table_cells_off_set
                }
            )
        )
    }

    /**
     * Keep table first column in view: a wide table in a reply
     * scrolls sideways on the narrow screen, and once its first
     * column (usually the row names) has slid away the values
     * left on screen belong to nothing readable. On pins that
     * column to the left edge while the rest scrolls under it.
     * Off by default, persisted; helperJs() reapplies it on
     * every key action, and this applies it to the main page
     * and any open popup now.
     */
    private fun toggleStickyTableFirstColumn() {
        val next = !stickyTableFirstColumnEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_STICKY_TABLE_FIRST_COLUMN, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_sticky_table_first_column_on_set
                } else {
                    R.string.keypad_sticky_table_first_column_off_set
                }
            )
        )
    }

    /**
     * Top-align table cells: when one cell in a reply table wraps
     * to many lines on the narrow screen, the shorter cells in
     * that row float halfway down it, so which values belong to
     * the row is hard to follow. On starts every cell at the top
     * of its row. Off by default, persisted; helperJs() reapplies
     * it on every key action, and this applies it to the main page
     * and any open popup now.
     */
    private fun toggleTopAlignTableCells() {
        val next = !topAlignTableCellsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_TOP_ALIGN_TABLE_CELLS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_top_align_table_cells_on_set
                } else {
                    R.string.keypad_top_align_table_cells_off_set
                }
            )
        )
    }

    /**
     * Bold table first column: the first column of a reply
     * table usually holds the row names, but it is drawn like
     * every value beside it, so on the narrow screen which row
     * a value belongs to is easy to lose. On bolds that column.
     * Off by default, persisted; helperJs() reapplies it on
     * every key action, and this applies it to the main page
     * and any open popup now.
     */
    private fun toggleBoldTableFirstColumn() {
        val next = !boldTableFirstColumnEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BOLD_TABLE_FIRST_COLUMN, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bold_table_first_column_on_set
                } else {
                    R.string.keypad_bold_table_first_column_off_set
                }
            )
        )
    }

    /**
     * Bigger table text: tables in replies are often drawn
     * smaller than the prose around them, so values are hard
     * to read on the narrow screen even when the rest of the
     * answer is fine. On grows just the table text. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleBiggerTableText() {
        val next = !biggerTableTextEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BIGGER_TABLE_TEXT, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bigger_table_text_on_set
                } else {
                    R.string.keypad_bigger_table_text_off_set
                }
            )
        )
    }

    /**
     * One-line table cells: a cell that wraps to many lines on
     * the narrow screen makes its whole row tall, so comparing
     * the values in one row means paging up and down inside it.
     * On keeps every cell of a table in a reply on one line;
     * the table scrolls sideways instead (pair it with Keep
     * table first column in view). Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     */
    private fun toggleOneLineTableCells() {
        val next = !oneLineTableCellsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_ONE_LINE_TABLE_CELLS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_one_line_table_cells_on_set
                } else {
                    R.string.keypad_one_line_table_cells_off_set
                }
            )
        )
    }

    /**
     * Tabular table numbers: proportional digits make 111 and
     * 888 different widths, so values in a column of a reply
     * table do not line up and comparing them down the column
     * is harder on the narrow screen. On gives tables in
     * replies equal-width lining digits. Off by default,
     * persisted; helperJs() reapplies it on every key action,
     * and this applies it to the main page and any open popup
     * now.
     */
    private fun toggleTabularTableNumbers() {
        val next = !tabularTableNumbersEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_TABULAR_TABLE_NUMBERS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_tabular_table_numbers_on_set
                } else {
                    R.string.keypad_tabular_table_numbers_off_set
                }
            )
        )
    }

    /**
     * Left-align table cells: the page centers or right-aligns
     * some columns of a reply table, so values start at a
     * different place on every row and scanning down a column
     * on the narrow screen means hunting for each start. On
     * starts every heading and body cell at the left edge.
     * Off by default, persisted; helperJs() reapplies it on
     * every key action, and this applies it to the main page
     * and any open popup now.
     */
    private fun toggleLeftAlignTableCells() {
        val next = !leftAlignTableCellsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_LEFT_ALIGN_TABLE_CELLS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_left_align_table_cells_on_set
                } else {
                    R.string.keypad_left_align_table_cells_off_set
                }
            )
        )
    }

    /**
     * Roomier table rows: wrapped values in neighbouring rows
     * of a reply table crowd each other at the page line
     * spacing, so telling where one row ends and the next
     * begins is harder while paging. On gives cells in reply
     * tables taller line spacing. Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     */
    private fun toggleRoomierTableRows() {
        val next = !roomierTableRowsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_ROOMIER_TABLE_ROWS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_roomier_table_rows_on_set
                } else {
                    R.string.keypad_roomier_table_rows_off_set
                }
            )
        )
    }

    /**
     * Space out list items: items in a reply list sit tight
     * against each other, so while paging it is hard to tell
     * where one item ends and the next begins. On puts a gap
     * after each list item in a message (never after the
     * last). Off by default, persisted; helperJs() reapplies
     * it on every key action, and this applies it to the main
     * page and any open popup now.
     */
    private fun toggleSpaceListItems() {
        val next = !spaceListItemsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SPACE_LIST_ITEMS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_space_list_items_on_set
                } else {
                    R.string.keypad_space_list_items_off_set
                }
            )
        )
    }

    /**
     * Indent nested lists: a sub-list in a reply starts almost
     * under its parent item on the narrow screen, so which
     * level an item belongs to is hard to tell while paging.
     * On pushes nested lists in messages further right. Off by
     * default, persisted; helperJs() reapplies it on every key
     * action, and this applies it to the main page and any
     * open popup now.
     */
    private fun toggleIndentNestedLists() {
        val next = !indentNestedListsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_INDENT_NESTED_LISTS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_indent_nested_lists_on_set
                } else {
                    R.string.keypad_indent_nested_lists_off_set
                }
            )
        )
    }

    /**
     * Stripe list items: neighbouring items in a reply list look
     * alike, so while paging it is hard to tell where a wrapped
     * item ends and the next begins. On shades every other item
     * in a message list. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies it to
     * the main page and any open popup now.
     */
    private fun toggleStripeListItems() {
        val next = !stripeListItemsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_STRIPE_LIST_ITEMS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_stripe_list_items_on_set
                } else {
                    R.string.keypad_stripe_list_items_off_set
                }
            )
        )
    }

    /**
     * Bigger list markers: bullets and numbers in reply lists
     * are drawn small, so scanning a list for its item starts
     * on the narrow screen is slow. On, the marker of each
     * item in a message list is larger and bold. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleBiggerListMarkers() {
        val next = !biggerListMarkersEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BIGGER_LIST_MARKERS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bigger_list_markers_on_set
                } else {
                    R.string.keypad_bigger_list_markers_off_set
                }
            )
        )
    }

    /**
     * Rule between list items: a long wrapped item and the next
     * one can blur together on the narrow screen even spaced or
     * striped. On draws a thin rule under every item in a message
     * list except the last. Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     */
    private fun toggleRuleBetweenListItems() {
        val next = !ruleBetweenListItemsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_RULE_BETWEEN_LIST_ITEMS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_rule_between_list_items_on_set
                } else {
                    R.string.keypad_rule_between_list_items_off_set
                }
            )
        )
    }

    /**
     * Bar beside quotes: a quoted passage in a reply can blend
     * into the answer around it on the narrow screen, so which
     * words are quoted is unclear while paging. On draws a
     * thick bar down the left of each quote in a message. Off
     * by default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleBarBesideQuotes() {
        val next = !barBesideQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BAR_BESIDE_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bar_beside_quotes_on_set
                } else {
                    R.string.keypad_bar_beside_quotes_off_set
                }
            )
        )
    }

    /**
     * Shade quotes: even barred, a long quoted passage in a
     * reply can read as the answer itself on the narrow
     * screen. On tints the background of each quote in a
     * message so its extent is plain at a glance. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleShadeQuotes() {
        val next = !shadeQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SHADE_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_shade_quotes_on_set
                } else {
                    R.string.keypad_shade_quotes_off_set
                }
            )
        )
    }

    /**
     * Italic quotes: a quoted passage can still read in the
     * same voice as the answer around it on the narrow
     * screen. On sets each quote in a message in italics so
     * the quoted voice stands apart while paging. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleItalicQuotes() {
        val next = !italicQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_ITALIC_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_italic_quotes_on_set
                } else {
                    R.string.keypad_italic_quotes_off_set
                }
            )
        )
    }

    /**
     * Bigger quotes: quoted words can sit at the same size as
     * the answer around them on the narrow screen. On sets
     * each quote in a message in larger type so it stands
     * out while paging. Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     */
    private fun toggleBiggerQuotes() {
        val next = !biggerQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BIGGER_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bigger_quotes_on_set
                } else {
                    R.string.keypad_bigger_quotes_off_set
                }
            )
        )
    }

    /**
     * Space around quotes: a quoted passage can sit tight
     * against the answer above and below it on the narrow
     * screen. On leaves clear space above and below each
     * quote in a message so its edges are plain while
     * paging. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies
     * it to the main page and any open popup now.
     */
    private fun toggleSpaceAroundQuotes() {
        val next = !spaceAroundQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SPACE_AROUND_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_space_around_quotes_on_set
                } else {
                    R.string.keypad_space_around_quotes_off_set
                }
            )
        )
    }

    /**
     * Bold quotes: a quoted passage can carry the same
     * weight as the answer around it on the narrow
     * screen. On sets each quote in a message in bold
     * type so quoted words stand out while paging. Off
     * by default, persisted; helperJs() reapplies it on
     * every key action, and this applies it to the main
     * page and any open popup now.
     */
    private fun toggleBoldQuotes() {
        val next = !boldQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BOLD_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bold_quotes_on_set
                } else {
                    R.string.keypad_bold_quotes_off_set
                }
            )
        )
    }

    /**
     * Indent quotes: a quoted passage can start at the
     * same left edge as the answer around it on the
     * narrow screen. On steps each quote in a message
     * in from the left so its start is plain while
     * paging. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies
     * it to the main page and any open popup now.
     */
    private fun toggleIndentQuotes() {
        val next = !indentQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_INDENT_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_indent_quotes_on_set
                } else {
                    R.string.keypad_indent_quotes_off_set
                }
            )
        )
    }

    /**
     * Pad inside quotes: quoted words can hug the edges of
     * their passage on the narrow screen, especially with a
     * bar or shading on. On leaves breathing room inside
     * each quote in a message so its words sit clear of
     * the edges while paging. Off by default, persisted;
     * helperJs() reapplies it on every key action, and
     * this applies it to the main page and any open
     * popup now.
     */
    private fun togglePadInsideQuotes() {
        val next = !padInsideQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_PAD_INSIDE_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_pad_inside_quotes_on_set
                } else {
                    R.string.keypad_pad_inside_quotes_off_set
                }
            )
        )
    }

    /**
     * Outline quotes: a quoted passage can blend into the
     * answer around it on the narrow screen, especially
     * with shading off. On draws a line around each quote
     * in a message so its edges are plain while paging.
     * Off by default, persisted; helperJs() reapplies it
     * on every key action, and this applies it to the
     * main page and any open popup now.
     */
    private fun toggleOutlineQuotes() {
        val next = !outlineQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_OUTLINE_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_outline_quotes_on_set
                } else {
                    R.string.keypad_outline_quotes_off_set
                }
            )
        )
    }

    /**
     * Line under quotes: where a quoted passage ends can be
     * hard to tell from the answer that follows it on the
     * narrow screen. On draws a line under each quote in a
     * message so its end is plain while paging. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleLineUnderQuotes() {
        val next = !lineUnderQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_LINE_UNDER_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_line_under_quotes_on_set
                } else {
                    R.string.keypad_line_under_quotes_off_set
                }
            )
        )
    }

    /**
     * Line above quotes: where a quoted passage starts can
     * be hard to tell from the answer before it on the
     * narrow screen. On draws a line above each quote in a
     * message so its start is plain while paging. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleLineAboveQuotes() {
        val next = !lineAboveQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_LINE_ABOVE_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_line_above_quotes_on_set
                } else {
                    R.string.keypad_line_above_quotes_off_set
                }
            )
        )
    }

    /**
     * Round corners on quotes: a shaded or outlined quoted
     * passage can look like a hard-edged box on the narrow
     * screen. On rounds the corners of each quote in a
     * message so the passage reads as one soft block while
     * paging. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies it
     * to the main page and any open popup now.
     */
    private fun toggleRoundCornersQuotes() {
        val next = !roundCornersQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_ROUND_CORNERS_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_round_corners_quotes_on_set
                } else {
                    R.string.keypad_round_corners_quotes_off_set
                }
            )
        )
    }

    /**
     * Shadow under quotes: a quoted passage can sit flat
     * against the answer around it on the narrow screen.
     * On casts a soft shadow under each quote in a
     * message so the passage lifts off the page while
     * paging. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies it
     * to the main page and any open popup now.
     */
    private fun toggleShadowUnderQuotes() {
        val next = !shadowUnderQuotesEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SHADOW_UNDER_QUOTES, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_shadow_under_quotes_on_set
                } else {
                    R.string.keypad_shadow_under_quotes_off_set
                }
            )
        )
    }


    /**
     * Shade code blocks: a code block can blend into the
     * prose around it on the narrow screen, especially when
     * the page draws it flat. On puts a tinted background
     * behind each code block in a message so where the code
     * starts and ends is plain while paging. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleShadeCodeBlocks() {
        val next = !shadeCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SHADE_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_shade_code_blocks_on_set
                } else {
                    R.string.keypad_shade_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Outline code blocks: shading alone can still leave a
     * flat code block's edges unclear against the prose on
     * the narrow screen. On draws a line around each code
     * block in a message so its boundary is plain while
     * paging. A border, not a CSS outline, so it can never
     * override the orange keypad highlight when the cursor
     * lands on the block. Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     */
    private fun toggleOutlineCodeBlocks() {
        val next = !outlineCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_OUTLINE_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_outline_code_blocks_on_set
                } else {
                    R.string.keypad_outline_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Shadow under code blocks: a shaded or outlined code
     * block can still sit flat against the prose around it
     * on the narrow screen. On casts a soft shadow under
     * each code block in a message so it lifts off the
     * answer while paging. Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     */
    private fun toggleShadowCodeBlocks() {
        val next = !shadowCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SHADOW_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_shadow_code_blocks_on_set
                } else {
                    R.string.keypad_shadow_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Space around code blocks: a code block can sit tight
     * against the prose above and below it on the narrow
     * screen. On leaves clear space around each code block
     * in a message so its edges are plain while paging.
     * Off by default, persisted; helperJs() reapplies it on
     * every key action, and this applies it to the main page
     * and any open popup now.
     */
    private fun toggleSpaceAroundCodeBlocks() {
        val next = !spaceAroundCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SPACE_AROUND_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_space_around_code_blocks_on_set
                } else {
                    R.string.keypad_space_around_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Pad inside code blocks: code can sit hard against the
     * edges of its block on the narrow screen, so the first
     * and last lines crowd the border. On leaves roomier
     * padding inside each code block in a message. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun togglePadInsideCodeBlocks() {
        val next = !padInsideCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_PAD_INSIDE_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_pad_inside_code_blocks_on_set
                } else {
                    R.string.keypad_pad_inside_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Round corners of code blocks: a shaded or outlined
     * code block can still read as a sharp-edged slab
     * against the prose on the narrow screen. On rounds
     * the corners of each code block in a message so it
     * reads as one soft block while paging. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleRoundCornersCodeBlocks() {
        val next = !roundCornersCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_ROUND_CORNERS_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_round_corners_code_blocks_on_set
                } else {
                    R.string.keypad_round_corners_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Indent code blocks: a code block starting flush with
     * the prose can be hard to tell apart from the words
     * around it on the narrow screen. On steps each code
     * block in a message in from the left edge so it reads
     * as set apart while paging. Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     */
    private fun toggleIndentCodeBlocks() {
        val next = !indentCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_INDENT_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_indent_code_blocks_on_set
                } else {
                    R.string.keypad_indent_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Bar beside code blocks: even indented, a code block can
     * run into the prose at its left edge on the narrow
     * screen. On draws a thick bar down the left side of
     * each code block in a message so its start is plain
     * while paging. Later than the outline rule, so the bar
     * stays thick when both are on. Off by default,
     * persisted; helperJs() reapplies it on every key
     * action, and this applies it to the main page and any
     * open popup now.
     */
    private fun toggleBarBesideCodeBlocks() {
        val next = !barBesideCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BAR_BESIDE_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bar_beside_code_blocks_on_set
                } else {
                    R.string.keypad_bar_beside_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Line under code blocks: a code block can run straight
     * into the prose below it on the narrow screen, so where
     * the code ends is easy to miss while paging. On draws a
     * line under each code block in a message. Later than
     * the outline rule, so the line stays clear when both
     * are on. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies it
     * to the main page and any open popup now.
     */
    private fun toggleLineUnderCodeBlocks() {
        val next = !lineUnderCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_LINE_UNDER_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_line_under_code_blocks_on_set
                } else {
                    R.string.keypad_line_under_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Line above code blocks: prose can run straight into a
     * code block below it on the narrow screen, so where the
     * code starts is easy to miss while paging. On draws a
     * line above each code block in a message. Later than
     * the outline rule, so the line stays clear when both
     * are on. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies it
     * to the main page and any open popup now.
     */
    private fun toggleLineAboveCodeBlocks() {
        val next = !lineAboveCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_LINE_ABOVE_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_line_above_code_blocks_on_set
                } else {
                    R.string.keypad_line_above_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Right line beside code blocks: a code block can run
     * straight to the right screen edge on the narrow
     * display, so where the code ends sideways is easy to
     * miss while paging. On draws a line down the right
     * side of each code block in a message. Later than the
     * outline rule, so the line stays clear when both are
     * on. Off by default, persisted; helperJs() reapplies
     * it on every key action, and this applies it to the
     * main page and any open popup now.
     */
    private fun toggleRightLineCodeBlocks() {
        val next = !rightLineCodeBlocksEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_RIGHT_LINE_CODE_BLOCKS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_right_line_code_blocks_on_set
                } else {
                    R.string.keypad_right_line_code_blocks_off_set
                }
            )
        )
    }

    /**
     * Space above headings: a heading can sit hard against
     * the paragraph above it on the narrow screen, so a new
     * section is easy to miss while paging. On leaves clear
     * space above each heading in a message. Off by
     * default, persisted; helperJs() reapplies it on every
     * key action, and this applies it to the main page and
     * any open popup now.
     */
    private fun toggleSpaceAboveHeadings() {
        val next = !spaceAboveHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SPACE_ABOVE_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_space_above_headings_on_set
                } else {
                    R.string.keypad_space_above_headings_off_set
                }
            )
        )
    }

    /**
     * Space below headings: a heading can sit hard against
     * the words it introduces on the narrow screen, so the
     * heading and its first paragraph read as one block
     * while paging. On leaves clear space below each
     * heading in a message. Off by default, persisted;
     * helperJs() reapplies it on every key action, and
     * this applies it to the main page and any open
     * popup now.
     */
    private fun toggleSpaceBelowHeadings() {
        val next = !spaceBelowHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SPACE_BELOW_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_space_below_headings_on_set
                } else {
                    R.string.keypad_space_below_headings_off_set
                }
            )
        )
    }

    /**
     * Line under headings: a heading can blend into the
     * words under it on the narrow screen, so where the
     * section title ends is easy to miss while paging.
     * On draws a line under each heading in a message.
     * Off by default, persisted; helperJs() reapplies it
     * on every key action, and this applies it to the
     * main page and any open popup now.
     */
    private fun toggleLineUnderHeadings() {
        val next = !lineUnderHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_LINE_UNDER_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_line_under_headings_on_set
                } else {
                    R.string.keypad_line_under_headings_off_set
                }
            )
        )
    }

    /**
     * Line above headings: prose can run straight into a
     * heading below it on the narrow screen, so where the
     * new section starts is easy to miss while paging.
     * On draws a line above each heading in a message.
     * Off by default, persisted; helperJs() reapplies it
     * on every key action, and this applies it to the
     * main page and any open popup now.
     */
    private fun toggleLineAboveHeadings() {
        val next = !lineAboveHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_LINE_ABOVE_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_line_above_headings_on_set
                } else {
                    R.string.keypad_line_above_headings_off_set
                }
            )
        )
    }

    /**
     * Bar beside headings: a heading can sit flush with the
     * prose around it on the narrow screen, so a section
     * title is easy to skim past while paging. On draws a
     * bar down the left side of each heading in a message.
     * Off by default, persisted; helperJs() reapplies it
     * on every key action, and this applies it to the
     * main page and any open popup now.
     */
    private fun toggleBarBesideHeadings() {
        val next = !barBesideHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BAR_BESIDE_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bar_beside_headings_on_set
                } else {
                    R.string.keypad_bar_beside_headings_off_set
                }
            )
        )
    }

    /**
     * Right line beside headings: with a bar down the left
     * side, a heading's right edge still runs into the
     * margin on the narrow screen, so where the title block
     * ends is easy to miss while paging. On draws a line
     * down the right side of each heading in a message.
     * Off by default, persisted; helperJs() reapplies it
     * on every key action, and this applies it to the
     * main page and any open popup now.
     */
    private fun toggleRightLineHeadings() {
        val next = !rightLineHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_RIGHT_LINE_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_right_line_headings_on_set
                } else {
                    R.string.keypad_right_line_headings_off_set
                }
            )
        )
    }

    /**
     * Outline around headings: bars and lines mark a
     * heading's sides, but its whole block can still
     * merge with the prose on the narrow screen. On
     * draws a line around each heading in a message.
     * Off by default, persisted; helperJs() reapplies
     * it on every key action, and this applies it to
     * the main page and any open popup now.
     */
    private fun toggleOutlineHeadings() {
        val next = !outlineHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_OUTLINE_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_outline_headings_on_set
                } else {
                    R.string.keypad_outline_headings_off_set
                }
            )
        )
    }

    /**
     * Shade behind headings: an outline frames a
     * heading, but its words still sit on the plain
     * page. On tints the ground behind each heading
     * in a message. Off by default, persisted;
     * helperJs() reapplies it on every key action,
     * and this applies it to the main page and any
     * open popup now.
     */
    private fun toggleShadeHeadings() {
        val next = !shadeHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SHADE_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_shade_headings_on_set
                } else {
                    R.string.keypad_shade_headings_off_set
                }
            )
        )
    }

    /**
     * Shadow under headings: shade tints the ground
     * behind a heading, but the block still sits flat
     * on the page. On drops a soft shadow under each
     * heading in a message. Off by default, persisted;
     * helperJs() reapplies it on every key action,
     * and this applies it to the main page and any
     * open popup now.
     */
    private fun toggleShadowHeadings() {
        val next = !shadowHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SHADOW_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_shadow_headings_on_set
                } else {
                    R.string.keypad_shadow_headings_off_set
                }
            )
        )
    }

    /**
     * Center headings: a shadow lifts a heading block,
     * but its words still start at the left edge like
     * prose. On centers each heading in a message. Off
     * by default, persisted; helperJs() reapplies it on
     * every key action, and this applies it to the main
     * page and any open popup now.
     */
    private fun toggleCenterHeadings() {
        val next = !centerHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_CENTER_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_center_headings_on_set
                } else {
                    R.string.keypad_center_headings_off_set
                }
            )
        )
    }

    /**
     * Underline headings: centering moves a heading on
     * its line, but its words can still read like prose.
     * On underlines each heading in a message. Off by
     * default, persisted; helperJs() reapplies it on
     * every key action, and this applies it to the main
     * page and any open popup now.
     */
    private fun toggleUnderlineHeadings() {
        val next = !underlineHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_UNDERLINE_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_underline_headings_on_set
                } else {
                    R.string.keypad_underline_headings_off_set
                }
            )
        )
    }

    /**
     * Uppercase headings: an underline marks a heading,
     * but its words still match the case of the prose
     * around them. On shows each heading in a message in
     * capital letters. Off by default, persisted;
     * helperJs() reapplies it on every key action, and
     * this applies it to the main page and any open
     * popup now. Copying still takes the original text.
     */
    private fun toggleUppercaseHeadings() {
        val next = !uppercaseHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_UPPERCASE_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_uppercase_headings_on_set
                } else {
                    R.string.keypad_uppercase_headings_off_set
                }
            )
        )
    }

    /**
     * Space heading letters: capital headings still pack
     * their letters tight like prose. On spreads each
     * heading's letters a little apart. Off by default,
     * persisted; helperJs() reapplies it on every key
     * action, and this applies it to the main page and
     * any open popup now. Copying still takes the
     * original text.
     */
    private fun toggleSpaceHeadingLetters() {
        val next = !spaceHeadingLettersEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SPACE_HEADING_LETTERS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_space_heading_letters_on_set
                } else {
                    R.string.keypad_space_heading_letters_off_set
                }
            )
        )
    }

    /**
     * Italic headings: spaced heading letters still stand
     * upright like prose. On leans each heading in a reply
     * into italics. Off by default, persisted; helperJs()
     * reapplies it on every key action, and this applies
     * it to the main page and any open popup now. Copying
     * still takes the original text.
     */
    private fun toggleItalicHeadings() {
        val next = !italicHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_ITALIC_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_italic_headings_on_set
                } else {
                    R.string.keypad_italic_headings_off_set
                }
            )
        )
    }

    /**
     * Bold headings: italic headings can still carry the
     * same weight as prose. On sets each heading in a reply
     * in extra-bold type. Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     * Copying still takes the original text.
     */
    private fun toggleBoldHeadings() {
        val next = !boldHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_BOLD_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_bold_headings_on_set
                } else {
                    R.string.keypad_bold_headings_off_set
                }
            )
        )
    }

    /**
     * Pad inside headings: a shaded or outlined heading
     * can crowd its own edges. On puts breathing room
     * around each heading in a reply. Off by default,
     * persisted; helperJs() reapplies it on every key
     * action, and this applies it to the main page and
     * any open popup now. Copying still takes the
     * original text.
     */
    private fun togglePadInsideHeadings() {
        val next = !padInsideHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_PAD_INSIDE_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_pad_inside_headings_on_set
                } else {
                    R.string.keypad_pad_inside_headings_off_set
                }
            )
        )
    }

    /**
     * Round heading corners: a shaded, outlined or padded
     * heading keeps square corners. On softens each heading
     * box in a reply. Off by default, persisted;
     * helperJs() reapplies it on every key action, and this
     * applies it to the main page and any open popup now.
     * Copying still takes the original text.
     */
    private fun toggleRoundCornersHeadings() {
        val next = !roundCornersHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_ROUND_CORNERS_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_round_corners_headings_on_set
                } else {
                    R.string.keypad_round_corners_headings_off_set
                }
            )
        )
    }

    /**
     * Indent headings: a heading box sits flush with the
     * prose edge. On steps each heading in a reply in
     * from the left, so the title block reads set apart
     * while paging. Off by default, persisted;
     * helperJs() reapplies it on every key action, and
     * this applies it to the main page and any open
     * popup now. Copying still takes the original text.
     */
    private fun toggleIndentHeadings() {
        val next = !indentHeadingsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_INDENT_HEADINGS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_indent_headings_on_set
                } else {
                    R.string.keypad_indent_headings_off_set
                }
            )
        )
    }

    /**
     * Space out heading words: the words in a heading can
     * pack tight like prose. On puts extra room between
     * the words of each heading in a reply, so the title
     * reads word by word while paging. Off by default,
     * persisted; helperJs() reapplies it on every key
     * action, and this applies it to the main page and
     * any open popup now. Copying still takes the
     * original text.
     */
    private fun toggleSpaceHeadingWords() {
        val next = !spaceHeadingWordsEnabled()
        activity.appPrefs.edit()
            .putBoolean(App.PREF_SPACE_HEADING_WORDS, next)
            .apply()
        val call = helperJs()
        activity.webViewOrNull?.evaluateJavascript(call, null)
        activity.popups.topPopup()?.evaluateJavascript(call, null)
        toast(
            activity.getString(
                if (next) {
                    R.string.keypad_space_heading_words_on_set
                } else {
                    R.string.keypad_space_heading_words_off_set
                }
            )
        )
    }

    /**
     * Turn off all reading tweaks: the page-look toggles
     * (hide scroll bars, calm motion, and the message, table,
     * list and quote styling under them) each have their own
     * menu entry, so undoing a pile of them meant hunting
     * every one down. This asks first (Cancel focused, right
     * softkey backs out), then turns them all off at once and
     * puts line spacing back to its default, applying the
     * plain page to the main view and any open popup now.
     * Text size, page zoom and the highlight are left alone:
     * those are how the phone stays readable, not decoration.
     * When none are on it says so instead of asking.
     */
    private fun confirmResetReadingTweaks() {
        val tweakPrefs = listOf(
                App.PREF_HIDE_SCROLL_BARS,
                App.PREF_CALM_MOTION,
                App.PREF_UNDERLINE_LINKS,
                App.PREF_WRAP_CODE_LINES,
                App.PREF_BOLD_MESSAGE_TEXT,
                App.PREF_FIT_TABLES,
                App.PREF_FIT_PICTURES,
                App.PREF_SPACE_PARAGRAPHS,
                App.PREF_OUTLINE_MESSAGES,
                App.PREF_BIGGER_CODE_TEXT,
                App.PREF_WIDEN_MESSAGES,
                App.PREF_FOLD_LONG_WORDS,
                App.PREF_HIDE_PAGE_HEADER,
                App.PREF_DIM_PICTURES,
                App.PREF_SHADE_REPLIES,
                App.PREF_BIGGER_HEADINGS,
                App.PREF_SHADE_TABLE_HEADINGS,
                App.PREF_STRIPE_TABLE_ROWS,
                App.PREF_STICKY_TABLE_HEADINGS,
                App.PREF_TABLE_GRID_LINES,
                App.PREF_PAD_TABLE_CELLS,
                App.PREF_STICKY_TABLE_FIRST_COLUMN,
                App.PREF_TOP_ALIGN_TABLE_CELLS,
                App.PREF_BOLD_TABLE_FIRST_COLUMN,
                App.PREF_BIGGER_TABLE_TEXT,
                App.PREF_ONE_LINE_TABLE_CELLS,
                App.PREF_TABULAR_TABLE_NUMBERS,
                App.PREF_LEFT_ALIGN_TABLE_CELLS,
                App.PREF_ROOMIER_TABLE_ROWS,
                App.PREF_SPACE_LIST_ITEMS,
                App.PREF_INDENT_NESTED_LISTS,
                App.PREF_STRIPE_LIST_ITEMS,
                App.PREF_BIGGER_LIST_MARKERS,
                App.PREF_RULE_BETWEEN_LIST_ITEMS,
                App.PREF_BAR_BESIDE_QUOTES,
                App.PREF_SHADE_QUOTES,
                App.PREF_ITALIC_QUOTES,
                App.PREF_BIGGER_QUOTES,
                App.PREF_SPACE_AROUND_QUOTES,
                App.PREF_BOLD_QUOTES,
                App.PREF_INDENT_QUOTES,
                App.PREF_PAD_INSIDE_QUOTES,
                App.PREF_OUTLINE_QUOTES,
                App.PREF_LINE_UNDER_QUOTES,
                App.PREF_LINE_ABOVE_QUOTES,
                App.PREF_ROUND_CORNERS_QUOTES,
                App.PREF_SHADOW_UNDER_QUOTES,
                App.PREF_SHADE_CODE_BLOCKS,
                App.PREF_OUTLINE_CODE_BLOCKS,
                App.PREF_SHADOW_CODE_BLOCKS,
                App.PREF_SPACE_AROUND_CODE_BLOCKS,
                App.PREF_PAD_INSIDE_CODE_BLOCKS,
                App.PREF_ROUND_CORNERS_CODE_BLOCKS,
                App.PREF_INDENT_CODE_BLOCKS,
                App.PREF_BAR_BESIDE_CODE_BLOCKS,
                App.PREF_LINE_UNDER_CODE_BLOCKS,
                App.PREF_LINE_ABOVE_CODE_BLOCKS,
                App.PREF_RIGHT_LINE_CODE_BLOCKS,
                App.PREF_SPACE_ABOVE_HEADINGS,
                App.PREF_SPACE_BELOW_HEADINGS,
                App.PREF_LINE_UNDER_HEADINGS,
                App.PREF_LINE_ABOVE_HEADINGS,
                App.PREF_BAR_BESIDE_HEADINGS,
                App.PREF_RIGHT_LINE_HEADINGS,
                App.PREF_OUTLINE_HEADINGS,
                App.PREF_SHADE_HEADINGS,
                App.PREF_SHADOW_HEADINGS,
                App.PREF_CENTER_HEADINGS,
                App.PREF_UNDERLINE_HEADINGS,
                App.PREF_UPPERCASE_HEADINGS,
                App.PREF_SPACE_HEADING_LETTERS,
                App.PREF_ITALIC_HEADINGS,
                App.PREF_BOLD_HEADINGS,
                App.PREF_PAD_INSIDE_HEADINGS,
                App.PREF_ROUND_CORNERS_HEADINGS,
                App.PREF_INDENT_HEADINGS,
                App.PREF_SPACE_HEADING_WORDS
        )
        val onCount = tweakPrefs.count {
            activity.appPrefs.getBoolean(it, false)
        } + if (lineSpacing() == LineSpacing.DEFAULT) 0 else 1
        if (onCount == 0) {
            toast(
                activity.getString(
                    R.string.keypad_reset_reading_tweaks_none
                )
            )
            return
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_reset_reading_tweaks_title)
            .setMessage(
                activity.getString(
                    R.string.keypad_reset_reading_tweaks_body, onCount
                )
            )
            .setPositiveButton(
                R.string.keypad_reset_reading_tweaks_confirm
            ) { _, _ ->
                val editor = activity.appPrefs.edit()
                tweakPrefs.forEach { editor.putBoolean(it, false) }
                editor.putInt(
                    App.PREF_LINE_SPACING, LineSpacing.DEFAULT
                )
                editor.apply()
                // Scroll bars are a view setting, not page style:
                // bring them back on the live views too.
                activity.setHideScrollBars(false)
                val call = helperJs()
                activity.webViewOrNull?.evaluateJavascript(call, null)
                activity.popups.topPopup()
                    ?.evaluateJavascript(call, null)
                toast(
                    activity.getString(
                        R.string.keypad_reset_reading_tweaks_done
                    )
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        dialog.focusNegativeButton()
    }

    /** Called from MainActivity.onResume: start watching for finishes. */
    fun startReplyWatch() {
        if (replyWatchRunning) return
        replyWatchRunning = true
        handler.postDelayed(replyWatchRunnable, REPLY_POLL_MS)
    }

    /** Called from MainActivity.onPause and shutdown. */
    fun stopReplyWatch() {
        replyWatchRunning = false
        handler.removeCallbacks(replyWatchRunnable)
        replyWatchState = ReplyWatch.State()
    }

    private fun pollReplyState() {
        if (!replyWatchRunning) return
        handler.postDelayed(replyWatchRunnable, REPLY_POLL_MS)
        // The toggles are read every poll so turning one on in the
        // menu takes effect without a relaunch; both off means no
        // page queries at all.
        if (!buzzOnReplyEnabled() && !autoReadReplyEnabled()) {
            replyWatchState = ReplyWatch.State()
            return
        }
        // A sign-in popup means the chat behind it is not generating;
        // asking it would only read a stale stop button.
        if (activity.popups.hasOpenPopup()) return
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.replyState();"
        ) { value ->
            if (!replyWatchRunning) return@evaluateJavascript
            val result = ReplyWatch.observe(
                replyWatchState,
                generating = parseJsString(value) == "generating",
                nowMs = SystemClock.uptimeMillis(),
            )
            replyWatchState = result.state
            if (result.buzz) {
                if (buzzOnReplyEnabled()) buzzReplyFinished()
                if (autoReadReplyEnabled()) readFinishedReply()
            }
        }
    }

    private fun buzzReplyFinished() {
        val vibrator = activity.getSystemService(Context.VIBRATOR_SERVICE)
            as? Vibrator
        if (vibrator?.hasVibrator() == true) {
            val pattern = longArrayOf(0L, 140L, 90L, 140L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(pattern, -1)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        }
        toast(activity.getString(R.string.keypad_reply_finished))
    }

    /**
     * Speak the reply that just finished (auto-read). Always the
     * newest answer — never a highlighted older message the cursor
     * happens to sit in — and never over a reading already under
     * way: that one was asked for, this one can be replayed from
     * the menu.
     */
    private fun readFinishedReply() {
        if (speaking || pausedReading || pendingRead != null) return
        val webView = activity.webViewOrNull ?: return
        webView.evaluateJavascript(
            helperJs() + "\nwindow.__flipgpt.messageText(true);"
        ) { value ->
            if (!replyWatchRunning || !autoReadReplyEnabled()) {
                return@evaluateJavascript
            }
            if (speaking || pausedReading || pendingRead != null) return@evaluateJavascript
            val text = parsePickedMessage(value)?.second
            if (!text.isNullOrEmpty() &&
                ReadAloud.chunks(text).isNotEmpty()
            ) {
                speakReply(text)
            }
        }
    }

    private fun showSignInHelp() {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.signin_help_title)
            .setMessage(R.string.signin_help_body)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        dialog.focusPositiveButton()
    }

    private fun showHelp() {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.keypad_help_title)
            .setMessage(R.string.keypad_help_body)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        dialog.focusPositiveButton()
    }

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    /** evaluateJavascript hands back a JSON-encoded value ("null", "\"text\""). */
    private fun parseJsString(value: String?): String? {
        if (value.isNullOrEmpty() || value == "null") return null
        return try {
            JSONTokener(value).nextValue() as? String
        } catch (t: Throwable) {
            null
        }
    }

    private companion object {
        val MODE_LABELS = arrayOf("abc", "Abc", "ABC", "123")
        const val MULTI_TAP_WINDOW_MS = 1_200L
        const val MENU_DISMISS_WAIT_MS = 350L

        /**
         * Stable key of every menu entry, in menuItems() order —
         * the Recent actions list is stored by these keys, never by
         * position, so inserting an entry cannot remap it. A new
         * entry gets a new key at its position; existing keys never
         * change, even if their label does. Must stay the same
         * length as menuItems().
         */
        val MENU_ACTION_KEYS = arrayOf(
            "composer", "paste", "starter_phrase", "line_break", "send_stop", "attach",
            "remove_attachment", "chat_tools",
            "voice", "dictate", "new_chat", "temporary", "chat_list",
            "search_chats", "choose_model", "chat_options",
            "highlighted_chat_options", "account", "latest", "top",
            "next_message", "previous_message", "go_to_message",
            "next_heading",
            "previous_heading", "next_code", "previous_code",
            "next_table", "previous_table", "next_link",
            "previous_link", "next_image", "previous_image",
            "next_list", "previous_list", "next_quote",
            "previous_quote", "next_paragraph",
            "previous_paragraph", "next_formula",
            "previous_formula", "mark_place", "return_place", "where",
            "reload", "forward", "stop_loading", "text_size", "page_zoom", "scroll_amount", "volume_scroll", "reading_speed", "reading_pitch",
            "keep_screen", "screen_brightness", "buzz", "auto_read", "highlight_size",
            "highlight_color", "multitap", "reopen_last_chat", "loading_progress", "webview_optimize", "load_images", "media_autoplay", "saved_copies", "desktop_site", "hide_status_bar", "lock_upright", "hide_scroll_bars", "calm_motion", "line_spacing", "underline_links", "wrap_code", "bold_text", "fit_tables", "fit_pictures", "space_paragraphs", "outline_messages", "bigger_code", "widen_messages", "fold_words", "hide_page_header", "dim_pictures", "shade_replies", "bigger_headings", "shade_table_headings", "stripe_table_rows", "sticky_table_headings", "table_grid_lines", "pad_table_cells", "sticky_table_first_column", "top_align_table_cells", "bold_table_first_column", "bigger_table_text", "one_line_table_cells", "tabular_table_numbers", "left_align_table_cells", "roomier_table_rows", "space_list_items", "indent_nested_lists", "stripe_list_items", "bigger_list_markers", "rule_between_list_items", "bar_beside_quotes", "shade_quotes", "italic_quotes", "bigger_quotes", "space_around_quotes", "bold_quotes", "indent_quotes", "pad_inside_quotes", "outline_quotes", "line_under_quotes", "line_above_quotes", "round_corners_quotes", "shadow_under_quotes", "shade_code_blocks", "outline_code_blocks", "shadow_code_blocks", "space_code_blocks", "pad_inside_code_blocks", "round_corners_code_blocks", "indent_code_blocks", "bar_beside_code_blocks", "line_under_code_blocks", "line_above_code_blocks", "right_line_code_blocks", "space_above_headings", "space_below_headings", "line_under_headings", "line_above_headings", "bar_beside_headings", "right_line_headings", "outline_headings", "shade_headings", "shadow_headings", "center_headings", "underline_headings", "uppercase_headings", "space_heading_letters", "italic_headings", "bold_headings", "pad_inside_headings", "round_corners_headings", "indent_headings", "space_heading_words", "reset_reading_tweaks", "settings", "check_updates", "webview_provider", "restart_app", "clear_cache", "clear_history", "sign_out",
            "share", "copy_address", "save_address", "print_address", "read_address", "open_address_browser", "open_address", "bookmarks", "bookmark_this", "unbookmark_this", "open_newest_bookmark", "open_oldest_bookmark", "remove_oldest_bookmark", "rename_bookmark_this", "rename_newest_bookmark", "rename_oldest_bookmark", "remove_newest_bookmark", "copy_chat", "share_chat", "save_chat", "save_message", "share_message", "print_message", "print_chat", "open_saved", "share_saved", "copy_reply",
            "copy_code", "share_code", "save_code", "print_code", "copy_table", "share_table", "save_table", "print_table", "copy_list", "share_list", "save_list", "print_list", "copy_quote", "share_quote", "save_quote", "print_quote", "copy_paragraph", "share_paragraph", "save_paragraph", "print_paragraph", "copy_formula", "share_formula", "save_formula", "print_formula",
            "copy_section", "share_section", "save_section", "print_section", "copy_heading", "share_heading", "save_heading", "print_heading", "copy_link", "share_link", "save_link", "print_link", "open_link", "read_chat", "read_reply", "read_section",
            "read_list", "read_table", "read_quote", "read_paragraph", "read_formula", "read_heading", "read_code", "read_link", "read_draft", "pause_reading", "skip_reading",
            "regenerate", "continue", "version", "rate",
            "edit_message", "clear_draft", "delete_word", "copy_draft",
            "cut_draft", "share_draft", "save_draft", "print_draft", "kept_draft", "undo", "redo", "caret_edge", "find", "image",
            "signin", "find_action", "recent", "az", "help",
        )

        /**
         * Positions of the three menu doorways, derived from
         * their stable keys above rather than written as numbers:
         * the hand-kept numbers had drifted one entry low, so
         * search hid Sign-in help instead of itself, the A-Z
         * list hid Recent actions and listed itself, and choosing
         * A-Z was recorded into Recent. Deriving them means
         * inserting a menu entry can never drift them again.
         */
        val MENU_SEARCH_INDEX = MENU_ACTION_KEYS.indexOf("find_action")
        val MENU_RECENT_INDEX = MENU_ACTION_KEYS.indexOf("recent")
        val MENU_AZ_INDEX = MENU_ACTION_KEYS.indexOf("az")

        const val REPLY_POLL_MS = 2_500L

        /** "draft:<chars>" token in the helper's backState answer. */
        val DRAFT_STATE = Regex("draft:(\\d+)")

        /** Classic phone-keypad cycles; the digit itself is last. */
        val MULTI_TAP_CYCLES = mapOf(
            KeyEvent.KEYCODE_0 to " 0",
            KeyEvent.KEYCODE_1 to ".,?!'-1",
            KeyEvent.KEYCODE_2 to "abc2",
            KeyEvent.KEYCODE_3 to "def3",
            KeyEvent.KEYCODE_4 to "ghi4",
            KeyEvent.KEYCODE_5 to "jkl5",
            KeyEvent.KEYCODE_6 to "mno6",
            KeyEvent.KEYCODE_7 to "pqrs7",
            KeyEvent.KEYCODE_8 to "tuv8",
            KeyEvent.KEYCODE_9 to "wxyz9",
            KeyEvent.KEYCODE_STAR to ".,?!'@*",
        )

        val TEXT_KEYS = setOf(
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2,
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5,
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8,
            KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_STAR,
            KeyEvent.KEYCODE_POUND, KeyEvent.KEYCODE_DEL,
        )

        val HANDLED_KEYS = setOf(
            KeyEvent.KEYCODE_SOFT_LEFT,
            KeyEvent.KEYCODE_SOFT_RIGHT,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ENDCALL,
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_CALL,
            KeyEvent.KEYCODE_FORWARD,
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_MOVE_HOME,
            KeyEvent.KEYCODE_MOVE_END,
            KeyEvent.KEYCODE_TAB,
        )

        /**
         * Idempotent page helper. Re-evaluated before every key action so it
         * survives SPA navigations without a document-start registration;
         * the guard makes repeat installs a no-op.
         */
        val HELPER_JS = """
            (function () {
              // One version value for both the guard and the installed
              // object below: when they were two literals they drifted
              // (guard 34, object 33), so every key re-ran this whole
              // script, resetting the cursor to null — Left/Right
              // stepping restarted at the first stop on every press —
              // and stacked another pair of focus listeners each time.
              var VERSION = 139;
              if (window.__flipgpt && window.__flipgpt.version === VERSION) return;
              var cursor = null;
              var highlightBig = false;
              var highlightColor = '#F09609';
              var calmMotion = false;
              var lineSpacing = 0;
              var underlineLinks = false;
              var wrapCodeLines = false;
              var boldMessageText = false;
              var fitTables = false;
              var fitPictures = false;
              var spaceParagraphs = false;
              var outlineMessages = false;
              var biggerCodeText = false;
              var widenMessages = false;
              var foldLongWords = false;
              var hidePageHeader = false;
              var dimPictures = false;
              var shadeReplies = false;
              var biggerHeadings = false;
              var shadeTableHeadings = false;
              var stripeTableRows = false;
              var stickyTableHeadings = false;
              var tableGridLines = false;
              var padTableCells = false;
              var stickyTableFirstColumn = false;
              var topAlignTableCells = false;
              var boldTableFirstColumn = false;
              var biggerTableText = false;
              var oneLineTableCells = false;
              var tabularTableNumbers = false;
              var leftAlignTableCells = false;
              var roomierTableRows = false;
              var spaceListItems = false;
              var indentNestedLists = false;
              var stripeListItems = false;
              var biggerListMarkers = false;
              var ruleBetweenListItems = false;
              var barBesideQuotes = false;
              var shadeQuotes = false;
              var italicQuotes = false;
              var biggerQuotes = false;
              var spaceAroundQuotes = false;
              var boldQuotes = false;
              var indentQuotes = false;
              var padInsideQuotes = false;
              var outlineQuotes = false;
              var lineUnderQuotes = false;
              var lineAboveQuotes = false;
              var roundCornersQuotes = false;
              var shadowUnderQuotes = false;
              var shadeCodeBlocks = false;
              var outlineCodeBlocks = false;
              var shadowCodeBlocks = false;
              var spaceAroundCodeBlocks = false;
              var padInsideCodeBlocks = false;
              var roundCornersCodeBlocks = false;
              var indentCodeBlocks = false;
              var barBesideCodeBlocks = false;
              var lineUnderCodeBlocks = false;
              var lineAboveCodeBlocks = false;
              var rightLineCodeBlocks = false;
              var spaceAboveHeadings = false;
              var spaceBelowHeadings = false;
              var lineUnderHeadings = false;
              var lineAboveHeadings = false;
              var barBesideHeadings = false;
              var rightLineHeadings = false;
              var outlineHeadings = false;
              var shadeHeadings = false;
              var shadowHeadings = false;
              var centerHeadings = false;
              var underlineHeadings = false;
              var uppercaseHeadings = false;
              var spaceHeadingLetters = false;
              var italicHeadings = false;
              var boldHeadings = false;
              var padInsideHeadings = false;
              var roundCornersHeadings = false;
              var indentHeadings = false;
              var spaceHeadingWords = false;
              var markedPlace = null;
              function ensureStyle() {
                var s = document.getElementById('flipgpt-key-style');
                if (!s) {
                  s = document.createElement('style');
                  s.id = 'flipgpt-key-style';
                  (document.head || document.documentElement).appendChild(s);
                }
                // Rewritten on every call so setHighlightStyle restyles
                // a cursor already on screen; same text when unchanged.
                s.textContent = (highlightBig ?
                  '.flipgpt-key-focus{outline:6px solid ' + highlightColor +
                  ' !important;outline-offset:3px !important;' +
                  'border-radius:4px !important;}' :
                  '.flipgpt-key-focus{outline:3px solid ' + highlightColor +
                  ' !important;outline-offset:2px !important;' +
                  'border-radius:4px !important;}') +
                  (calmMotion ?
                  // Near-instant, not none: page code that waits for
                  // an animation or transition to end still gets its
                  // end event, so drawers and menus finish opening
                  // instead of hanging half-shown.
                  '*,*::before,*::after{' +
                  'animation-duration:0.01ms !important;' +
                  'animation-iteration-count:1 !important;' +
                  'transition-duration:0.01ms !important;' +
                  'scroll-behavior:auto !important;}' : '') +
                  (lineSpacing ?
                  // Message text only: paragraphs, list items and
                  // quotes spread out; code blocks, buttons and
                  // menus keep the page spacing, so controls do
                  // not grow and code stays aligned.
                  '[data-message-author-role] p,' +
                  '[data-message-author-role] li,' +
                  '[data-message-author-role] blockquote{' +
                  'line-height:' + (lineSpacing / 100) +
                  ' !important;}' : '') +
                  (underlineLinks ?
                  // Message links only: drawer and menu links are
                  // controls, not citations, and keep their page
                  // look. Offset keeps the rule clear of descenders.
                  '[data-message-author-role] a[href]{' +
                  'text-decoration-line:underline !important;' +
                  'text-decoration-thickness:1px !important;' +
                  'text-underline-offset:2px !important;}' : '') +
                  (wrapCodeLines ?
                  // Message code only: long lines fold at the
                  // screen edge instead of running off it, where
                  // no key could scroll sideways to reach them.
                  // pre-wrap keeps indentation and blank lines;
                  // anywhere breaks a single over-long token.
                  '[data-message-author-role] pre,' +
                  '[data-message-author-role] pre code{' +
                  'white-space:pre-wrap !important;' +
                  'overflow-wrap:anywhere !important;' +
                  'word-break:break-word !important;}' +
                  '[data-message-author-role] pre{' +
                  'overflow-x:hidden !important;}' : '') +
                  (boldMessageText ?
                  // Message words only, same size: semibold
                  // paragraphs, list items, quotes and table
                  // cells stand out without Text size making
                  // every answer longer to page through.
                  // Headings keep their weight; code and
                  // buttons are not in the rule.
                  '[data-message-author-role] p,' +
                  '[data-message-author-role] li,' +
                  '[data-message-author-role] blockquote,' +
                  '[data-message-author-role] td{' +
                  'font-weight:600 !important;}' : '') +
                  (fitTables ?
                  // Message tables only: squeezed to the screen
                  // width with fixed layout so every column is
                  // on screen, long cell words folded instead
                  // of pushing a column off the edge where no
                  // key could scroll sideways to it.
                  '[data-message-author-role] table{' +
                  'table-layout:fixed !important;' +
                  'width:100% !important;' +
                  'max-width:100% !important;}' +
                  '[data-message-author-role] td,' +
                  '[data-message-author-role] th{' +
                  'overflow-wrap:anywhere !important;' +
                  'word-break:break-word !important;}' : '') +
                  (fitPictures ?
                  // Message media only: a wide picture, video
                  // or embed is capped at the screen width so
                  // none of it runs off the edge where no key
                  // could scroll sideways to it. Height follows
                  // the width, so nothing is stretched. Drawer
                  // and composer media keep their page size.
                  '[data-message-author-role] img,' +
                  '[data-message-author-role] video,' +
                  '[data-message-author-role] canvas{' +
                  'max-width:100% !important;' +
                  'height:auto !important;}' +
                  '[data-message-author-role] iframe,' +
                  '[data-message-author-role] embed,' +
                  '[data-message-author-role] object{' +
                  'max-width:100% !important;}' : '') +
                  (spaceParagraphs ?
                  // Message blocks only: clear air around
                  // paragraphs, list items and quotes, more
                  // above headings, so each block stands on
                  // its own while paging by keypress. Code
                  // blocks and controls keep page spacing.
                  '[data-message-author-role] p,' +
                  '[data-message-author-role] blockquote{' +
                  'margin-top:0.9em !important;' +
                  'margin-bottom:0.9em !important;}' +
                  '[data-message-author-role] li{' +
                  'margin-top:0.35em !important;' +
                  'margin-bottom:0.35em !important;}' +
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4{' +
                  'margin-top:1.3em !important;' +
                  'margin-bottom:0.6em !important;}' : '') +
                  (outlineMessages ?
                  // A quiet line around every turn, so where one
                  // message ends and the next begins is plain
                  // while paging. Outline, not border, so nothing
                  // shifts; the cursor message is left out so the
                  // orange highlight stays the only line on it.
                  '[data-message-author-role]' +
                  ':not(.flipgpt-key-focus){' +
                  'outline:1px solid rgba(128,128,128,0.55) ' +
                  '!important;' +
                  'outline-offset:4px !important;' +
                  'border-radius:8px !important;}' : '') +
                  (biggerCodeText ?
                  // Message code only: drawn larger than the
                  // page sets it, prose untouched. The inner
                  // code inherits, so the growth happens once,
                  // not twice. Copying still takes the
                  // original text.
                  '[data-message-author-role] pre{' +
                  'font-size:1.2em !important;' +
                  'line-height:1.5 !important;}' +
                  '[data-message-author-role] pre code{' +
                  'font-size:inherit !important;}' : '') +
                  (widenMessages ?
                  // Each turn uses the full screen width with
                  // a slim edge instead of the page centred
                  // column, so fewer pages per reply. The
                  // parent rule frees the column the turn
                  // sits in; where :has is unsupported that
                  // one rule is dropped and the turn rule
                  // still applies.
                  '[data-message-author-role]{' +
                  'max-width:100% !important;' +
                  'width:100% !important;' +
                  'margin-left:0 !important;' +
                  'margin-right:0 !important;' +
                  'padding-left:4px !important;' +
                  'padding-right:4px !important;' +
                  'box-sizing:border-box !important;}' +
                  'div:has(>[data-message-author-role]){' +
                  'max-width:100% !important;' +
                  'padding-left:4px !important;' +
                  'padding-right:4px !important;' +
                  'box-sizing:border-box !important;}' : '') +
                  (foldLongWords ?
                  // Message prose only: a long link, hash or
                  // other unbroken word folds at the screen
                  // edge instead of running off it where no
                  // key could scroll sideways to the rest.
                  // Code blocks keep their own wrap choice;
                  // copying still takes the original text.
                  '[data-message-author-role] p,' +
                  '[data-message-author-role] li,' +
                  '[data-message-author-role] blockquote,' +
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] a[href]{' +
                  'overflow-wrap:anywhere !important;' +
                  'word-break:break-word !important;}' : '') +
                  (hidePageHeader ?
                  // The page header (model switcher and chat
                  // buttons) sits over every screenful on the
                  // 480x800 display; the menu already carries
                  // those actions, so hiding it gives the chat
                  // the whole height while reading. Choosing
                  // the menu entry again brings it back.
                  'header{display:none !important;}' : '') +
                  (dimPictures ?
                  // A bright picture or video in a reply can
                  // glare on the small screen at night; dim
                  // message media only, words untouched.
                  // Saving a picture still takes the original
                  // file. Choosing it again restores brightness.
                  '[data-message-author-role] img,' +
                  '[data-message-author-role] video,' +
                  '[data-message-author-role] canvas{' +
                  'filter:brightness(0.7) !important;}' : '') +
                  (shadeReplies ?
                  // Assistant replies only: a light tint
                  // behind the whole turn, so a reply stands
                  // apart from your own messages while paging
                  // a long thread. Works on light and dark
                  // page themes; the orange cursor outline
                  // still sits on top.
                  '[data-message-author-role="assistant"]{' +
                  'background-color:rgba(128,128,128,0.16) ' +
                  '!important;' +
                  'border-radius:8px !important;}' : '') +
                  (biggerHeadings ?
                  // Headings in a reply are barely larger
                  // than the words around them on the small
                  // screen, so scanning a long answer by its
                  // headings is hard. Grow headings only;
                  // body text and code keep their size.
                  '[data-message-author-role] h1{' +
                  'font-size:1.5em !important;' +
                  'line-height:1.25 !important;}' +
                  '[data-message-author-role] h2{' +
                  'font-size:1.35em !important;' +
                  'line-height:1.25 !important;}' +
                  '[data-message-author-role] h3{' +
                  'font-size:1.25em !important;' +
                  'line-height:1.25 !important;}' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'font-size:1.15em !important;' +
                  'line-height:1.25 !important;}' : '') +
                  (shadeTableHeadings ?
                  // Table headings in a reply only: a tint
                  // and bold type behind the heading row, so
                  // which column a value sits under stays
                  // plain while paging a wide table on the
                  // narrow screen. Body cells keep their
                  // look; copying still takes the original.
                  '[data-message-author-role] th{' +
                  'background-color:rgba(128,128,128,0.22) ' +
                  '!important;' +
                  'font-weight:700 !important;}' : '') +
                  (stripeTableRows ?
                  // Every second body row of a table in a
                  // reply only: a light tint so one row can
                  // be followed across the narrow screen
                  // while paging. Heading row and odd rows
                  // keep their look; copying still takes
                  // the original text.
                  '[data-message-author-role] tbody ' +
                  'tr:nth-child(even) td{' +
                  'background-color:rgba(128,128,128,0.12) ' +
                  '!important;}' : '') +
                  (stickyTableHeadings ?
                  // Pin a message table's heading row to
                  // the top while its rows scroll under
                  // it, so the column names stay in view
                  // on a long table. The solid background
                  // stops rows showing through the pinned
                  // headings; Canvas follows the page
                  // theme where the WebView knows it, the
                  // grey is the fallback where it does not.
                  '[data-message-author-role] thead th{' +
                  'position:sticky !important;' +
                  'top:0 !important;' +
                  'z-index:1 !important;' +
                  'background-color:#767676 !important;' +
                  'background-color:Canvas !important;}' : '') +
                  (tableGridLines ?
                  // A quiet edge around every cell of a table
                  // in a reply, so which column a value sits
                  // under stays plain on the narrow screen.
                  // Cell words and copying keep the original.
                  '[data-message-author-role] th,' +
                  '[data-message-author-role] td{' +
                  'border:1px solid rgba(128,128,128,0.45) ' +
                  '!important;}' : '') +
                  (padTableCells ?
                  // Breathing room inside every cell of a
                  // table in a reply, so one column does not
                  // run into the next on the narrow screen.
                  // Cell words and copying keep the original.
                  '[data-message-author-role] th,' +
                  '[data-message-author-role] td{' +
                  'padding:0.45em 0.6em !important;}' : '') +
                  (stickyTableFirstColumn ?
                  // Pin a message table's first column to
                  // the left while a wide table scrolls
                  // sideways under it, so the row names
                  // stay beside their values. The solid
                  // background stops cells showing through;
                  // Canvas follows the page theme where the
                  // WebView knows it, grey is the fallback.
                  // The corner cell sits above both pins.
                  '[data-message-author-role] tr>th:first-child,' +
                  '[data-message-author-role] tr>td:first-child{' +
                  'position:sticky !important;' +
                  'left:0 !important;' +
                  'z-index:1 !important;' +
                  'background-color:#767676 !important;' +
                  'background-color:Canvas !important;}' +
                  '[data-message-author-role] thead ' +
                  'th:first-child{z-index:2 !important;}' : '') +
                  (topAlignTableCells ?
                  // Start every cell of a table in a reply
                  // at the top of its row, so a short value
                  // does not float halfway down a row whose
                  // other cells wrapped to many lines.
                  // Copying still takes the original text.
                  '[data-message-author-role] th,' +
                  '[data-message-author-role] td{' +
                  'vertical-align:top !important;}' : '') +
                  (boldTableFirstColumn ?
                  // Bold the first column of a table in a
                  // reply (usually the row names), so which
                  // row a value belongs to stays plain while
                  // paging across the narrow screen.
                  // Copying still takes the original text.
                  '[data-message-author-role] tr>th:first-child,' +
                  '[data-message-author-role] tr>td:first-child{' +
                  'font-weight:600 !important;}' : '') +
                  (biggerTableText ?
                  // Tables in replies are often drawn smaller
                  // than the prose around them; grow just the
                  // table text so values stay readable without
                  // enlarging the whole page. Copying still
                  // takes the original text.
                  '[data-message-author-role] table{' +
                  'font-size:1.18em !important;}' : '') +
                  (oneLineTableCells ?
                  // Keep every cell of a table in a reply
                  // on one line, so a wrapped cell cannot
                  // make its row many lines tall; the
                  // table scrolls sideways instead.
                  // Copying still takes the original text.
                  '[data-message-author-role] th,' +
                  '[data-message-author-role] td{' +
                  'white-space:nowrap !important;}' : '') +
                  (tabularTableNumbers ?
                  // Equal-width lining digits in tables in
                  // replies, so values line up down a column
                  // instead of shifting with digit shapes.
                  // Copying still takes the original text.
                  '[data-message-author-role] table{' +
                  'font-variant-numeric:tabular-nums ' +
                  'lining-nums !important;}' : '') +
                  (leftAlignTableCells ?
                  // Start every cell of a table in a reply
                  // at the left edge, so scanning down a
                  // column does not hunt for each value
                  // start where the page centered it.
                  // Copying still takes the original text.
                  '[data-message-author-role] th,' +
                  '[data-message-author-role] td{' +
                  'text-align:left !important;}' : '') +
                  (roomierTableRows ?
                  // Taller line spacing inside cells of a
                  // table in a reply, so wrapped values in
                  // neighbouring rows do not crowd each
                  // other on the narrow screen. Copying
                  // still takes the original text.
                  '[data-message-author-role] th,' +
                  '[data-message-author-role] td{' +
                  'line-height:1.55 !important;}' : '') +
                  (spaceListItems ?
                  // A gap after each list item in a reply
                  // (never after the last), so one item ending
                  // and the next beginning is clear while
                  // paging. Copying still takes original text.
                  '[data-message-author-role] li:not(:last-child){' +
                  'margin-bottom:0.55em !important;}' : '') +
                  (indentNestedLists ?
                  // Push a sub-list in a reply further right
                  // than its parent item, so which level an
                  // item belongs to is clear on the narrow
                  // screen. Copying still takes original text.
                  '[data-message-author-role] li ul,' +
                  '[data-message-author-role] li ol{' +
                  'margin-left:1.1em !important;' +
                  'padding-left:0.9em !important;}' : '') +
                  (stripeListItems ?
                  // Shade every other item in a reply list, so
                  // a wrapped item and the next one do not blur
                  // together while paging. Copying still takes
                  // the original text.
                  '[data-message-author-role] li:nth-child(even){' +
                  'background:rgba(127,127,127,0.16) !important;}' : '') +
                  (biggerListMarkers ?
                  // Larger, bold bullets and numbers in reply
                  // lists, so each item start is easy to find
                  // while paging. Copying still takes the
                  // original text.
                  '[data-message-author-role] li::marker{' +
                  'font-size:1.3em !important;' +
                  'font-weight:700 !important;}' : '') +
                  (ruleBetweenListItems ?
                  // A thin rule under each item in a reply list
                  // except the last, so where one wrapped item
                  // ends and the next begins is unmistakable
                  // while paging. Copying still takes the
                  // original text.
                  '[data-message-author-role] ' +
                  'li:not(:last-child){' +
                  'border-bottom:1px solid ' +
                  'rgba(127,127,127,0.45) !important;' +
                  'padding-bottom:0.35em !important;}' : '') +
                  (barBesideQuotes ?
                  // A thick bar down the left of a quoted
                  // passage in a reply, so quoted words do
                  // not blend into the answer around them
                  // while paging. Copying still takes
                  // original text.
                  '[data-message-author-role] blockquote{' +
                  'border-left:4px solid ' +
                  'rgba(127,127,127,0.65) !important;' +
                  'padding-left:0.7em !important;' +
                  'margin-left:0.2em !important;}' : '') +
                  (shadeQuotes ?
                  // A tinted background behind each quoted
                  // passage in a reply, so how far the quote
                  // runs is plain at a glance while paging.
                  // Copying still takes the original text.
                  '[data-message-author-role] blockquote{' +
                  'background:rgba(127,127,127,0.14) ' +
                  '!important;' +
                  'padding:0.45em 0.7em !important;' +
                  'border-radius:6px !important;}' : '') +
                  (italicQuotes ?
                  // Italics for each quoted passage in a
                  // reply, so the quoted voice reads apart
                  // from the answer around it while paging.
                  // Copying still takes original text.
                  '[data-message-author-role] blockquote{' +
                  'font-style:italic !important;}' : '') +
                  (biggerQuotes ?
                  // Larger type for each quoted passage in
                  // a reply, so quoted words stand out from
                  // the answer around them while paging.
                  // Copying still takes the original text.
                  '[data-message-author-role] blockquote{' +
                  'font-size:1.12em !important;' +
                  'line-height:1.5 !important;}' : '') +
                  (spaceAroundQuotes ?
                  // Clear space above and below each
                  // quoted passage in a reply, so its
                  // edges are plain while paging.
                  // Copying still takes original text.
                  '[data-message-author-role] blockquote{' +
                  'margin-top:1em !important;' +
                  'margin-bottom:1em !important;}' : '') +
                  (boldQuotes ?
                  // Bold type for each quoted passage in
                  // a reply, so quoted words carry more
                  // weight than the answer around them
                  // while paging. Copying still takes
                  // original text.
                  '[data-message-author-role] blockquote{' +
                  'font-weight:700 !important;}' : '') +
                  (indentQuotes ?
                  // Stepped in from the left for each
                  // quoted passage in a reply, so where
                  // the quote starts is plain while
                  // paging. Copying still takes
                  // original text.
                  '[data-message-author-role] blockquote{' +
                  'margin-left:1.2em !important;' +
                  'margin-right:0.4em !important;}' : '') +
                  (padInsideQuotes ?
                  // Breathing room inside each quoted
                  // passage in a reply, so its words do
                  // not hug the edges while paging.
                  // Copying still takes original text.
                  '[data-message-author-role] blockquote{' +
                  'padding:0.55em 0.8em !important;}' : '') +
                  (outlineQuotes ?
                  // A line around each quoted passage
                  // in a reply, so its edges are plain
                  // while paging. Copying still takes
                  // original text.
                  '[data-message-author-role] blockquote{' +
                  'outline:1px solid rgba(127,127,127,0.65) ' +
                  '!important;' +
                  'outline-offset:2px !important;}' : '') +
                  (lineUnderQuotes ?
                  // A line under each quoted passage in
                  // a reply, so where the quote ends is
                  // plain while paging. Copying still
                  // takes the original text.
                  '[data-message-author-role] blockquote{' +
                  'border-bottom:2px solid ' +
                  'rgba(127,127,127,0.65) !important;' +
                  'padding-bottom:0.45em !important;}' : '') +
                  (lineAboveQuotes ?
                  // A line above each quoted passage in
                  // a reply, so where the quote starts is
                  // plain while paging. Copying still
                  // takes the original text.
                  '[data-message-author-role] blockquote{' +
                  'border-top:2px solid ' +
                  'rgba(127,127,127,0.65) !important;' +
                  'padding-top:0.45em !important;}' : '') +
                  (roundCornersQuotes ?
                  // Rounded corners on each quoted
                  // passage in a reply, so a shaded or
                  // outlined quote reads as one soft
                  // block while paging. Copying still
                  // takes the original text.
                  '[data-message-author-role] blockquote{' +
                  'border-radius:10px !important;}' : '') +
                  (shadowUnderQuotes ?
                  // A soft shadow under each quoted
                  // passage in a reply, so the quote
                  // lifts off the answer around it
                  // while paging. Copying still
                  // takes the original text.
                  '[data-message-author-role] blockquote{' +
                  'box-shadow:0 3px 8px ' +
                  'rgba(0,0,0,0.35) !important;}' : '') +
                  (shadeCodeBlocks ?
                  // A tinted background behind each code
                  // block in a reply, so where the code
                  // starts and ends is plain while
                  // paging. Copying still takes the
                  // original text.
                  '[data-message-author-role] pre{' +
                  'background:rgba(127,127,127,0.18) ' +
                  '!important;' +
                  'padding:0.55em 0.7em !important;' +
                  'border-radius:6px !important;}' : '') +
                  (outlineCodeBlocks ?
                  // A line around each code block in a
                  // reply, so its boundary is plain while
                  // paging. A border, not an outline, so
                  // the orange keypad highlight still wins
                  // when the cursor lands on the block.
                  // Copying still takes the original text.
                  '[data-message-author-role] pre{' +
                  'border:1px solid ' +
                  'rgba(127,127,127,0.65) !important;}' : '') +
                  (shadowCodeBlocks ?
                  // A soft shadow under each code block
                  // in a reply, so the block lifts off
                  // the prose around it while paging.
                  // Copying still takes the original
                  // text.
                  '[data-message-author-role] pre{' +
                  'box-shadow:0 3px 8px ' +
                  'rgba(0,0,0,0.35) !important;}' : '') +
                  (spaceAroundCodeBlocks ?
                  // Clear space above and below each
                  // code block in a reply, so its edges
                  // are plain while paging. Copying
                  // still takes the original text.
                  '[data-message-author-role] pre{' +
                  'margin-top:1em !important;' +
                  'margin-bottom:1em !important;}' : '') +
                  (padInsideCodeBlocks ?
                  // Roomier padding inside each code
                  // block in a reply, so the code clears
                  // the block edges while paging. Later
                  // than the shade rule, so it wins over
                  // the shade padding when both are on.
                  // Copying still takes the original
                  // text.
                  '[data-message-author-role] pre{' +
                  'padding:1em 1.1em !important;}' : '') +
                  (roundCornersCodeBlocks ?
                  // Rounded corners on each code block
                  // in a reply, so a shaded or outlined
                  // block reads as one soft block while
                  // paging. Later than the shade rule,
                  // so it wins over the shade rounding
                  // when both are on. Copying still
                  // takes the original text.
                  '[data-message-author-role] pre{' +
                  'border-radius:12px !important;}' : '') +
                  (indentCodeBlocks ?
                  // Each code block in a reply stepped
                  // in from the left edge, so it reads
                  // as set apart from the prose while
                  // paging. Copying still takes the
                  // original text.
                  '[data-message-author-role] pre{' +
                  'margin-left:0.9em !important;}' : '') +
                  (barBesideCodeBlocks ?
                  // A thick bar down the left side of
                  // each code block in a reply, so where
                  // the code starts is plain while
                  // paging. Later than the outline rule,
                  // so the bar stays thick when both are
                  // on. Copying still takes the
                  // original text.
                  '[data-message-author-role] pre{' +
                  'border-left:4px solid ' +
                  'rgba(127,127,127,0.8) !important;}' : '') +
                  (lineUnderCodeBlocks ?
                  // A line under each code block in a
                  // reply, so where the code ends and
                  // the prose resumes is plain while
                  // paging. Later than the outline
                  // rule, so the line stays clear when
                  // both are on. Copying still takes
                  // the original text.
                  '[data-message-author-role] pre{' +
                  'border-bottom:2px solid ' +
                  'rgba(127,127,127,0.8) !important;}' : '') +
                  (lineAboveCodeBlocks ?
                  // A line above each code block in a
                  // reply, so where the prose stops and
                  // the code starts is plain while
                  // paging. Later than the outline
                  // rule, so the line stays clear when
                  // both are on. Copying still takes
                  // the original text.
                  '[data-message-author-role] pre{' +
                  'border-top:2px solid ' +
                  'rgba(127,127,127,0.8) !important;}' : '') +
                  (rightLineCodeBlocks ?
                  // A line down the right side of each
                  // code block in a reply, so where the
                  // code ends at the screen edge is plain
                  // while paging. Later than the outline
                  // rule, so the line stays clear when
                  // both are on. Copying still takes the
                  // original text.
                  '[data-message-author-role] pre{' +
                  'border-right:2px solid ' +
                  'rgba(127,127,127,0.8) !important;}' : '') +
                  (spaceAboveHeadings ?
                  // Clear space above each heading in a
                  // reply, so a new section stands apart
                  // from the paragraph above it while
                  // paging. Copying still takes the
                  // original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'margin-top:1.4em !important;}' : '') +
                  (spaceBelowHeadings ?
                  // Clear space below each heading in a
                  // reply, so it stands apart from the
                  // words it introduces while paging.
                  // Copying still takes the original
                  // text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'margin-bottom:0.9em !important;}' : '') +
                  (lineUnderHeadings ?
                  // A line under each heading in a
                  // reply, so where the section title
                  // ends is plain while paging.
                  // Copying still takes the original
                  // text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'border-bottom:2px solid ' +
                  'rgba(127,127,127,0.8) !important;' +
                  'padding-bottom:0.2em !important;}' : '') +
                  (lineAboveHeadings ?
                  // A line above each heading in a
                  // reply, so where the new section
                  // starts is plain while paging.
                  // Copying still takes the original
                  // text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'border-top:2px solid ' +
                  'rgba(127,127,127,0.8) !important;' +
                  'padding-top:0.2em !important;}' : '') +
                  (barBesideHeadings ?
                  // A bar down the left side of each
                  // heading in a reply, so a section
                  // title stands out from the prose
                  // around it while paging. Copying
                  // still takes the original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'border-left:4px solid ' +
                  'rgba(127,127,127,0.8) !important;' +
                  'padding-left:0.4em !important;}' : '') +
                  (rightLineHeadings ?
                  // A line down the right side of each
                  // heading in a reply, later than the bar
                  // rule so the line stays clear when both
                  // are on. Copying still takes the
                  // original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'border-right:2px solid ' +
                  'rgba(127,127,127,0.8) !important;' +
                  'padding-right:0.4em !important;}' : '') +
                  (outlineHeadings ?
                  // A line around each heading in a
                  // reply, later than the side rules
                  // so the whole block stays plain
                  // when they are on too. Copying
                  // still takes the original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'outline:1px solid ' +
                  'rgba(127,127,127,0.65) !important;' +
                  'outline-offset:2px !important;}' : '') +
                  (shadeHeadings ?
                  // A tinted ground behind each heading
                  // in a reply, later than the outline
                  // rule so frame and tint compose.
                  // Copying still takes the original
                  // text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'background:rgba(127,127,127,0.14) ' +
                  '!important;' +
                  'padding:0.2em 0.4em !important;' +
                  'border-radius:4px !important;}' : '') +
                  (shadowHeadings ?
                  // A soft shadow under each heading
                  // in a reply, later than the shade
                  // rule so tint and shadow compose.
                  // Copying still takes the original
                  // text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'box-shadow:0 3px 6px ' +
                  'rgba(127,127,127,0.45) !important;}' : '') +
                  (centerHeadings ?
                  // Centered heading words in a reply,
                  // later than the shadow rule so the
                  // lifted block and its centered title
                  // compose. Copying still takes the
                  // original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'text-align:center !important;}' : '') +
                  (underlineHeadings ?
                  // Underlined heading words in a reply,
                  // later than the centering rule so the
                  // centered title and its underline
                  // compose. Copying still takes the
                  // original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'text-decoration:underline !important;' +
                  'text-underline-offset:0.15em !important;}' : '') +
                  (uppercaseHeadings ?
                  // Capital-letter heading words in a
                  // reply, later than the underline rule
                  // so the line and the capitals compose.
                  // Copying still takes the original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'text-transform:uppercase !important;}' : '') +
                  (spaceHeadingLetters ?
                  // Spaced-out heading letters in a reply,
                  // later than the capitals rule so the two
                  // compose. Copying still takes the
                  // original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'letter-spacing:0.08em !important;}' : '') +
                  (italicHeadings ?
                  // Italic heading words in a reply, later
                  // than the letter-spacing rule so lean and
                  // spacing compose. Copying still takes
                  // the original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'font-style:italic !important;}' : '') +
                  (boldHeadings ?
                  // Extra-bold heading words in a reply,
                  // later than the italic rule so weight
                  // and lean compose. Copying still takes
                  // the original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'font-weight:800 !important;}' : '') +
                  (padInsideHeadings ?
                  // Breathing room inside a heading in a
                  // reply, later than the extra-bold rule
                  // so padding and weight compose. Copying
                  // still takes the original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'padding:0.35em 0.5em !important;}' : '') +
                  (roundCornersHeadings ?
                  // Softened corners on a heading box in a
                  // reply, later than the padding rule so
                  // they compose. Copying still takes the
                  // original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'border-radius:0.4em !important;}' : '') +
                  (indentHeadings ?
                  // Each heading in a reply stepped in
                  // from the left edge, later than the
                  // rounded-corners rule so they
                  // compose. Copying still takes the
                  // original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'margin-left:0.6em !important;}' : '') +
                  (spaceHeadingWords ?
                  // Extra room between the words of
                  // each heading in a reply, later
                  // than the indent rule so they
                  // compose. Copying still takes the
                  // original text.
                  '[data-message-author-role] h1,' +
                  '[data-message-author-role] h2,' +
                  '[data-message-author-role] h3,' +
                  '[data-message-author-role] h4,' +
                  '[data-message-author-role] h5,' +
                  '[data-message-author-role] h6{' +
                  'word-spacing:0.18em !important;}' : '');
              }
              function visible(el) {
                if (!el || !el.getBoundingClientRect) return false;
                var r = el.getBoundingClientRect();
                if (r.width < 4 || r.height < 4) return false;
                // Off-canvas horizontally = a closed drawer (the chat-list
                // sidebar): its links must not join Left/Right stepping,
                // or the orange cursor walks onto invisible items and
                // movement looks jammed. Below-the-fold stays visible:
                // stepping scrolls those into view on purpose.
                if (r.right <= 0 || r.left >= window.innerWidth) return false;
                var st = window.getComputedStyle(el);
                return st.display !== 'none' && st.visibility !== 'hidden' &&
                  st.opacity !== '0';
              }
              function isEditable(el) {
                if (!el) return false;
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'textarea') return true;
                if (tag === 'input') {
                  var t = (el.type || 'text').toLowerCase();
                  return ['text','search','email','password','url','tel','number'].indexOf(t) >= 0;
                }
                return el.isContentEditable === true;
              }
              function composer() {
                var sels = ['#prompt-textarea',
                  'div[contenteditable="true"][role="textbox"]',
                  'div[contenteditable="true"]', 'textarea[placeholder]'];
                for (var i = 0; i < sels.length; i++) {
                  var el = document.querySelector(sels[i]);
                  if (el && visible(el)) return el;
                }
                return null;
              }
              function focusables(scope) {
                // Page menus/popovers (attach menu, model picker, a
                // message's ... menu) are usually divs with menuitem /
                // option / tab roles, not buttons: without those roles
                // Left/Right stepped straight past an open menu and it
                // could not be operated at all on a keypad. With a scope
                // (the open menu/modal) only its own items are stops:
                // stepping must never wander onto the page behind it,
                // and a long chat's 300-stop cap must not cut the menu
                // items (usually last in the DOM) out of the list.
                var sel = 'a[href],button,input,textarea,select,summary,img,' +
                  '[contenteditable="true"],[role="button"],[role="link"],' +
                  '[role="menuitem"],[role="menuitemcheckbox"],' +
                  '[role="menuitemradio"],[role="option"],[role="tab"],' +
                  '[role="switch"],[role="checkbox"],[role="radio"],[tabindex]';
                var all = (scope || document).querySelectorAll(sel);
                var out = [];
                for (var i = 0; i < all.length && out.length < 300; i++) {
                  var el = all[i];
                  if (el.disabled) continue;
                  // tabindex -1 normally means "not a stop", but page
                  // menus give every item but one tabindex -1 (roving
                  // tabindex); those items are exactly what stepping
                  // must reach, so menu roles are exempt.
                  var role = el.getAttribute ? el.getAttribute('role') : null;
                  var menuRole = role === 'menuitem' ||
                    role === 'menuitemcheckbox' || role === 'menuitemradio' ||
                    role === 'option' || role === 'tab';
                  if (el.getAttribute && el.getAttribute('tabindex') === '-1' &&
                      !isEditable(el) && !menuRole) continue;
                  if (el.getAttribute && el.getAttribute('aria-hidden') === 'true') continue;
                  if (el.getAttribute &&
                      el.getAttribute('aria-disabled') === 'true') continue;
                  // A button/link nested inside a menu item is the same
                  // stop twice; step the wrapper only. A text field
                  // inside a menu (search box) still steps on its own.
                  if (!isEditable(el) && el.parentElement && el.parentElement.closest &&
                      el.parentElement.closest(
                        '[role="menuitem"],[role="option"],[role="tab"]')) continue;
                  if (!visible(el)) continue;
                  if ((el.tagName || '').toLowerCase() === 'img') {
                    // Pictures join the stepping so a specific one can be
                    // chosen for share/save — but not icons/avatars, and
                    // not one already covered by its link/button wrapper.
                    var r = el.getBoundingClientRect();
                    if (r.width < 48 || r.height < 48) continue;
                    if (!(el.currentSrc || el.src)) continue;
                    if (el.closest && el.closest('a,button,[role="button"]')) continue;
                  }
                  out.push(el);
                }
                return out;
              }
              function imageSrc(img) {
                return img ? (img.currentSrc || img.src || null) : null;
              }
              // Single-indicator ownership: the orange class and real DOM
              // focus (the page's blue ring) must never show together.
              function realFocus() {
                var a = document.activeElement;
                if (!a || a === document.body ||
                    a === document.documentElement || !a.blur) return null;
                return a;
              }
              function clearRealFocus() {
                var a = realFocus();
                if (a) { try { a.blur(); } catch (e) {} }
              }
              function unmark() {
                var old = document.querySelectorAll('.flipgpt-key-focus');
                for (var i = 0; i < old.length; i++) {
                  old[i].classList.remove('flipgpt-key-focus');
                }
              }
              function mark(el, keepScroll) {
                ensureStyle();
                unmark();
                cursor = el;
                if (el) {
                  // Real focus owns the indicator while it exists; the
                  // cursor position is still remembered for resuming.
                  if (!realFocus()) el.classList.add('flipgpt-key-focus');
                  if (!keepScroll) {
                    try { el.scrollIntoView({block: 'center', inline: 'nearest'}); } catch (e) {}
                  }
                }
              }
              // Typing hand-off: orange steps aside, the page's own focus
              // ring is the one indicator. If focus does not take (the
              // page or focus guard refused it), orange comes back so
              // the user is never left with no indicator at all.
              function handOff(el) {
                cursor = el;
                unmark();
                window.__flipgptKeyFocusUntil = Date.now() + 5000;
                try { el.scrollIntoView({block: 'center', inline: 'nearest'}); } catch (e) {}
                el.focus();
                if (document.activeElement !== el) mark(el);
              }
              // A synthetic click can steal real focus onto the button
              // (blue ring beside the orange cursor), or the page may
              // move focus into a text field it opened. Settle to one
              // indicator: a field the page opened keeps focus; typing
              // focus the click stole is handed back to the field; any
              // other leftover focus is blurred and orange marks the
              // clicked element.
              function clickTarget(el) {
                var before = realFocus();
                var typing = (before && isEditable(before)) ? before : null;
                el.click();
                var a = realFocus();
                if (a && isEditable(a) && a !== typing) {
                  cursor = el;
                  unmark();
                } else if (typing && typing.isConnected && visible(typing)) {
                  handOff(typing);
                } else {
                  clearRealFocus();
                  mark(el);
                }
              }
              // Scrolling is not typing: a blue ring left on a button must
              // not ride along beside the orange cursor. An editable
              // focus (menu jump while typing) is left alone.
              function clearStrayFocus() {
                var a = realFocus();
                if (a && !isEditable(a)) {
                  clearRealFocus();
                  if (cursor && cursor.isConnected) mark(cursor, true);
                }
              }
              // Page-initiated focus (autofocus, share settle, dialogs):
              // an editable taking real focus retires the orange class;
              // when real focus later leaves entirely, orange resumes on
              // the remembered cursor instead of vanishing.
              document.addEventListener('focusin', function (e) {
                if (isEditable(e.target)) {
                  cursor = e.target;
                  unmark();
                }
              }, true);
              document.addEventListener('focusout', function () {
                setTimeout(function () {
                  if (!realFocus() && cursor && cursor.isConnected &&
                      visible(cursor)) {
                    mark(cursor, true);
                  }
                }, 0);
              }, true);
              function liveCursor() {
                if (cursor && cursor.isConnected && visible(cursor)) return cursor;
                cursor = null;
                return null;
              }
              function dispatchInput(el, type, data) {
                try {
                  el.dispatchEvent(new InputEvent('input',
                    {bubbles: true, inputType: type, data: data}));
                } catch (e) {
                  var ev = document.createEvent('Event');
                  ev.initEvent('input', true, false);
                  el.dispatchEvent(ev);
                }
              }
              function insertText(s) {
                var el = document.activeElement;
                if (!isEditable(el)) return false;
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input' || tag === 'textarea') {
                  var a = el.selectionStart, b = el.selectionEnd;
                  if (a === null || a === undefined) { a = el.value.length; b = a; }
                  if (el.setRangeText) {
                    el.setRangeText(s, a, b, 'end');
                  } else {
                    el.value = el.value.slice(0, a) + s + el.value.slice(b);
                    try { el.selectionStart = el.selectionEnd = a + s.length; } catch (e) {}
                  }
                  dispatchInput(el, 'insertText', s);
                  return true;
                }
                if (document.execCommand &&
                    document.execCommand('insertText', false, s)) return true;
                var sel = window.getSelection();
                if (sel && sel.rangeCount) {
                  var r = sel.getRangeAt(0);
                  r.deleteContents();
                  var n = document.createTextNode(s);
                  r.insertNode(n);
                  r.setStartAfter(n);
                  r.collapse(true);
                  sel.removeAllRanges();
                  sel.addRange(r);
                  dispatchInput(el, 'insertText', s);
                  return true;
                }
                return false;
              }
              function insertStarter(s) {
                // A menu starter phrase lands at the cursor like
                // pasted text, except a leading space is added when
                // the draft right before the cursor does not end in
                // whitespace — otherwise the phrase glues onto the
                // last typed word. Pasted text stays exact; only
                // starters get the space.
                var el = document.activeElement;
                if (!isEditable(el)) return false;
                var before = '';
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input' || tag === 'textarea') {
                  var a = el.selectionStart;
                  if (a !== null && a !== undefined && a > 0) {
                    before = String(el.value || '').charAt(a - 1);
                  }
                } else {
                  var sel = window.getSelection();
                  if (sel && sel.rangeCount) {
                    var r = sel.getRangeAt(0);
                    var node = r.startContainer;
                    if (node && node.nodeType === 3 &&
                        r.startOffset > 0) {
                      before = String(node.textContent || '')
                        .charAt(r.startOffset - 1);
                    } else if (r.startOffset > 0) {
                      // Caret after an element (a line break, say):
                      // already separated, no space owed.
                      before = ' ';
                    }
                  }
                }
                if (before && !/\s/.test(before)) s = ' ' + s;
                return insertText(s);
              }
              function insertLineBreak() {
                var el = document.activeElement;
                if (!isEditable(el)) return 'none';
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input') return 'single';
                if (tag === 'textarea') {
                  return insertText('\n') ? 'ok' : 'none';
                }
                // Contenteditable composer: Enter sends, Shift+Enter is
                // the page's own new-line gesture, but a keypad has no
                // Shift. Ask the editor for a paragraph break first and
                // only believe it if the text actually changed — some
                // editors report success and do nothing.
                function snapshot() {
                  return (el.innerText !== undefined ? el.innerText
                    : el.textContent || '') + '|' + (el.innerHTML || '');
                }
                var before = snapshot();
                if (document.execCommand) {
                  document.execCommand('insertParagraph', false, null);
                  if (snapshot() !== before) return 'ok';
                  document.execCommand('insertLineBreak', false, null);
                  if (snapshot() !== before) return 'ok';
                }
                try {
                  el.dispatchEvent(new KeyboardEvent('keydown', {
                    key: 'Enter', code: 'Enter', keyCode: 13, which: 13,
                    shiftKey: true, bubbles: true, cancelable: true
                  }));
                } catch (e) {}
                if (snapshot() !== before) return 'ok';
                if (insertText('\n') && snapshot() !== before) return 'ok';
                // Last resort: a plain <br> at the caret, announced as
                // an ordinary edit so the page re-reads the box.
                var sel = window.getSelection();
                if (sel && sel.rangeCount) {
                  var r = sel.getRangeAt(0);
                  if (el.contains(r.commonAncestorContainer)) {
                    r.deleteContents();
                    var br = document.createElement('br');
                    r.insertNode(br);
                    r.setStartAfter(br);
                    r.collapse(true);
                    sel.removeAllRanges();
                    sel.addRange(r);
                    dispatchInput(el, 'insertParagraph', null);
                    return 'ok';
                  }
                }
                return 'none';
              }
              function deleteBackward() {
                var el = document.activeElement;
                if (!isEditable(el)) return false;
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input' || tag === 'textarea') {
                  var a = el.selectionStart, b = el.selectionEnd;
                  if (a === null || a === undefined) {
                    a = el.value.length; b = a;
                  }
                  if (a === b) {
                    if (a <= 0) return false;
                    a = a - 1;
                  }
                  if (el.setRangeText) {
                    el.setRangeText('', a, b, 'end');
                  } else {
                    el.value = el.value.slice(0, a) + el.value.slice(b);
                    try { el.selectionStart = el.selectionEnd = a; } catch (e) {}
                  }
                  dispatchInput(el, 'deleteContentBackward', null);
                  return true;
                }
                return !!(document.execCommand &&
                  document.execCommand('delete', false, null));
              }
              // Clear typed text: the field being edited, else the
              // composer. Behind an open page menu/modal only a field
              // inside it counts, so a draft can never be cleared out
              // from under a dialog the user is looking at; that case
              // answers -2 so the app can say close the menu first.
              function draftTarget() {
                var menu = openMenu();
                var a = document.activeElement;
                if (isEditable(a) && visible(a)) {
                  if (menu && !menu.contains(a)) return 'menu';
                  return a;
                }
                if (menu) return 'menu';
                return composer();
              }
              function draftTextLength(el) {
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input' || tag === 'textarea') {
                  return (el.value || '').length;
                }
                var text = el.innerText;
                if (text === undefined || text === null) {
                  text = el.textContent || '';
                }
                // An empty composer still holds placeholder markup
                // whose text is blank lines; that is no draft.
                return text.replace(/\u00a0/g, ' ').trim().length;
              }
              function draftLength() {
                var el = draftTarget();
                if (el === 'menu') return -2;
                if (!el) return -1;
                return draftTextLength(el);
              }
              // Copy typed text: same target rules as clearDraft.
              // Answers a one-line header plus the text, so the app
              // can tell a menu refusal, a password field (never
              // copied), an over-long draft (refused whole, never
              // truncated) and an empty box apart. Placeholder-only
              // composer markup trims to nothing: no draft.
              function draftText() {
                var el = draftTarget();
                if (el === 'menu') return 'menu\n';
                if (!el) return 'none\n';
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input' &&
                    (el.type || '').toLowerCase() === 'password') {
                  return 'password\n';
                }
                var text;
                if (tag === 'input' || tag === 'textarea') {
                  text = el.value || '';
                } else {
                  text = el.innerText;
                  if (text === undefined || text === null) {
                    text = el.textContent || '';
                  }
                  text = text.replace(/\u00a0/g, ' ');
                }
                text = text.replace(/^\s+|\s+$/g, '');
                if (!text) return 'none\n';
                if (text.length > 100000) return 'long\n';
                return 'ok\n' + text;
              }
              function clearDraft() {
                var el = draftTarget();
                if (el === 'menu') return -2;
                if (!el) return -1;
                var count = draftTextLength(el);
                if (count <= 0) return 0;
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input' || tag === 'textarea') {
                  if (document.activeElement !== el) handOff(el);
                  if (el.setRangeText) {
                    el.setRangeText('', 0, (el.value || '').length, 'end');
                  } else {
                    el.value = '';
                  }
                  dispatchInput(el, 'deleteContentBackward', null);
                } else {
                  // Contenteditable composer: focus first (orange
                  // steps aside, one indicator), select everything in
                  // the box and delete it through the editor, so the
                  // page sees the same edit a touch select-all makes.
                  if (document.activeElement !== el) handOff(el);
                  var done = false;
                  try {
                    var sel = window.getSelection();
                    var range = document.createRange();
                    range.selectNodeContents(el);
                    sel.removeAllRanges();
                    sel.addRange(range);
                    done = !!(document.execCommand &&
                      document.execCommand('delete', false, null));
                  } catch (e) { done = false; }
                  if (!done || draftTextLength(el) > 0) {
                    el.textContent = '';
                    dispatchInput(el, 'deleteContentBackward', null);
                  }
                }
                return draftTextLength(el) > 0 ? 0 : count;
              }
              // Delete last word: fixing one mistyped word otherwise
              // costs a Delete press per character, and a keypad has
              // no Ctrl+Backspace. Same target rules as clearDraft:
              // the field being edited, else the composer, never a
              // field behind an open page menu/modal (-2). A live
              // selection goes as-is; otherwise the word before the
              // caret goes, with any spaces between it and the caret.
              // Answers how many characters actually went, 0 when
              // there is nothing before the caret to take.
              function wordStartBefore(text, caret) {
                var i = caret;
                while (i > 0 && /\s/.test(text.charAt(i - 1))) i--;
                if (i <= 0) return 0;
                var first = text.charAt(i - 1);
                var wordy = /[A-Za-z0-9_']/.test(first) ||
                  first.charCodeAt(0) > 127;
                var j = i;
                while (j > 0) {
                  var c = text.charAt(j - 1);
                  if (/\s/.test(c)) break;
                  var cWordy = /[A-Za-z0-9_']/.test(c) ||
                    c.charCodeAt(0) > 127;
                  if (cWordy !== wordy) break;
                  j--;
                }
                return j;
              }
              function deleteLastWord() {
                var el = draftTarget();
                if (el === 'menu') return -2;
                if (!el) return -1;
                var before = draftTextLength(el);
                if (before <= 0) return 0;
                // Counted exactly per branch below: the trimmed draft
                // length overcounts when a trailing space survives
                // the word (it trims away in the after-count only).
                var removed = 0;
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input' || tag === 'textarea') {
                  var value = el.value || '';
                  var caret = el.selectionStart;
                  var end = el.selectionEnd;
                  if (caret === null || caret === undefined) {
                    caret = value.length; end = caret;
                  }
                  if (end === null || end === undefined) end = caret;
                  var start = end > caret ? caret :
                    wordStartBefore(value, caret);
                  if (start >= end) return 0;
                  // Read the caret before focusing: handOff may move
                  // it, and the explicit range below is the truth.
                  if (document.activeElement !== el) handOff(el);
                  if (el.setRangeText) {
                    el.setRangeText('', start, end, 'end');
                  } else {
                    el.value = value.slice(0, start) + value.slice(end);
                    try { el.selectionStart = el.selectionEnd = start; }
                    catch (e) {}
                  }
                  dispatchInput(el, 'deleteContentBackward', null);
                  removed = (value.length - (el.value || '').length);
                } else {
                  // Contenteditable composer: let the browser extend
                  // the caret back one word, then delete through the
                  // editor so the page sees an ordinary edit. The
                  // extension is only believed inside this box — at
                  // the very start it would otherwise reach into the
                  // page behind the composer and eat a reply word.
                  if (document.activeElement !== el) handOff(el);
                  var sel = window.getSelection();
                  if (!sel) return 0;
                  var range = sel.rangeCount ? sel.getRangeAt(0) : null;
                  if (!range || !el.contains(range.commonAncestorContainer)) {
                    range = document.createRange();
                    range.selectNodeContents(el);
                    range.collapse(false);
                    sel.removeAllRanges();
                    sel.addRange(range);
                  }
                  if (range.collapsed) {
                    if (!sel.modify) return 0;
                    var saved = range.cloneRange();
                    try { sel.modify('extend', 'backward', 'word'); }
                    catch (e) { return 0; }
                    if (!sel.rangeCount) return 0;
                    var extended = sel.getRangeAt(0);
                    if (extended.collapsed ||
                        !el.contains(extended.startContainer) ||
                        !el.contains(extended.endContainer) ||
                        extended.endContainer !== saved.endContainer ||
                        extended.endOffset !== saved.endOffset) {
                      sel.removeAllRanges();
                      sel.addRange(saved);
                      return 0;
                    }
                  }
                  var rawBefore = (el.innerText !== undefined &&
                    el.innerText !== null ? el.innerText :
                    (el.textContent || '')).length;
                  var done = false;
                  try {
                    done = !!(document.execCommand &&
                      document.execCommand('delete', false, null));
                  } catch (e) { done = false; }
                  if (!done) {
                    try {
                      sel.getRangeAt(0).deleteContents();
                      dispatchInput(el, 'deleteContentBackward', null);
                    } catch (e) { return 0; }
                  }
                  var rawAfter = (el.innerText !== undefined &&
                    el.innerText !== null ? el.innerText :
                    (el.textContent || '')).length;
                  removed = rawBefore - rawAfter;
                }
                return removed > 0 ? removed : 0;
              }
              // Undo/redo typing: no Ctrl+Z (or Ctrl+Shift+Z) on
              // a keypad, so ask the editor to walk its own edit
              // history. Same target rules as clearDraft. Answers
              // characters left + 1 when the editor changed
              // something (an emptied box is still a real undo),
              // 0 when it had nothing, -2 behind an open page
              // menu/modal. The text itself is compared, not just
              // the length: undoing a paste of the same length as
              // what it replaced still counts.
              function draftRawText(el) {
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input' || tag === 'textarea') {
                  return el.value || '';
                }
                var text = el.innerText;
                if (text === undefined || text === null) {
                  text = el.textContent || '';
                }
                return text;
              }
              function editHistory(command) {
                var el = draftTarget();
                if (el === 'menu') return -2;
                if (!el) return -1;
                if (document.activeElement !== el) handOff(el);
                if (document.activeElement !== el) return 0;
                var tag = (el.tagName || '').toLowerCase();
                if (tag !== 'input' && tag !== 'textarea') {
                  // Keep the caret inside the box: an undo with the
                  // selection out in the page could edit a reply.
                  var sel = window.getSelection();
                  var range = sel && sel.rangeCount ?
                    sel.getRangeAt(0) : null;
                  if (!range ||
                      !el.contains(range.commonAncestorContainer)) {
                    try {
                      range = document.createRange();
                      range.selectNodeContents(el);
                      range.collapse(false);
                      sel.removeAllRanges();
                      sel.addRange(range);
                    } catch (e) { return 0; }
                  }
                }
                var before = draftRawText(el);
                var done = false;
                try {
                  done = !!(document.execCommand &&
                    document.execCommand(command, false, null));
                } catch (e) { done = false; }
                var after = draftRawText(el);
                if (!done && after === before) return 0;
                if (after === before) return 0;
                return draftTextLength(el) + 1;
              }
              function undoTyping() { return editHistory('undo'); }
              function redoTyping() { return editHistory('redo'); }
              // Start/end of typed text: no Home/End key on a
              // keypad, so one menu entry toggles the caret between
              // the two ends of the draft. Anywhere but the very
              // start goes to the start first (fixing the first
              // word is the usual errand); choosing it again goes
              // to the end to keep typing. Same target rules as
              // clearDraft. Answers start/end/menu/none.
              function caretEdge() {
                var el = draftTarget();
                if (el === 'menu') return 'menu';
                if (!el || draftTextLength(el) <= 0) return 'none';
                var tag = (el.tagName || '').toLowerCase();
                var atStart = false;
                if (tag === 'input' || tag === 'textarea') {
                  atStart = document.activeElement === el &&
                    el.selectionStart === 0 && el.selectionEnd === 0;
                } else if (document.activeElement === el) {
                  var sel0 = window.getSelection();
                  var range0 = sel0 && sel0.rangeCount ?
                    sel0.getRangeAt(0) : null;
                  if (range0 && range0.collapsed &&
                      el.contains(range0.commonAncestorContainer)) {
                    try {
                      var pre = document.createRange();
                      pre.selectNodeContents(el);
                      pre.setEnd(range0.startContainer,
                        range0.startOffset);
                      atStart = pre.toString().length === 0;
                    } catch (e) { atStart = false; }
                  }
                }
                if (document.activeElement !== el) handOff(el);
                if (document.activeElement !== el) return 'none';
                if (tag === 'input' || tag === 'textarea') {
                  var pos = atStart ? (el.value || '').length : 0;
                  try { el.setSelectionRange(pos, pos); }
                  catch (e) {
                    try {
                      el.selectionStart = el.selectionEnd = pos;
                    } catch (e2) { return 'none'; }
                  }
                  el.scrollTop = atStart ? el.scrollHeight : 0;
                  el.scrollLeft = atStart ? el.scrollWidth : 0;
                } else {
                  try {
                    var sel = window.getSelection();
                    var range = document.createRange();
                    range.selectNodeContents(el);
                    range.collapse(!atStart);
                    sel.removeAllRanges();
                    sel.addRange(range);
                  } catch (e) { return 'none'; }
                  el.scrollTop = atStart ? el.scrollHeight : 0;
                  if (el.scrollIntoView) {
                    try {
                      el.scrollIntoView({ block: 'nearest' });
                    } catch (e) {}
                  }
                }
                return atStart ? 'end' : 'start';
              }
              // The topmost open page menu/popover/modal, if any. These
              // are what Back must close before it pauses typing,
              // navigates, or exits; a non-modal dialog (a banner) is
              // not one, so it can never swallow Back.
              var lastDismissedMenu = null;
              function openMenu() {
                var els = document.querySelectorAll(
                  '[role="menu"],[role="listbox"],' +
                  '[role="dialog"][aria-modal="true"]');
                var found = null;
                for (var i = 0; i < els.length; i++) {
                  if (visible(els[i])) found = els[i];
                }
                return found;
              }
              // A modal dialog alone (not a menu/listbox): typing focus
              // must land inside it, never in the composer behind it.
              // A plain menu does not trap typing that way.
              function openModal() {
                var els = document.querySelectorAll(
                  '[role="dialog"][aria-modal="true"]');
                var found = null;
                for (var i = 0; i < els.length; i++) {
                  if (visible(els[i])) found = els[i];
                }
                return found;
              }
              function menuClosed(m) {
                return !m || !m.isConnected || !visible(m);
              }
              // After a menu closes, settle the one indicator: a cursor
              // that was inside it is gone with it, and real focus the
              // page returned to the menu's trigger becomes the orange
              // cursor instead of a leftover blue ring.
              function settleDismissed(m) {
                if (cursor && m && m.contains && m.contains(cursor)) {
                  cursor = null;
                  unmark();
                }
                var a = realFocus();
                if (a && !isEditable(a)) {
                  clearRealFocus();
                  if (a.isConnected && visible(a)) mark(a, true);
                }
              }
              function dispatchEscape(target) {
                var types = ['keydown', 'keyup'];
                for (var i = 0; i < types.length; i++) {
                  var ev;
                  try {
                    ev = new KeyboardEvent(types[i], {
                      key: 'Escape', code: 'Escape',
                      keyCode: 27, which: 27, bubbles: true,
                      cancelable: true
                    });
                  } catch (e) {
                    ev = document.createEvent('Event');
                    ev.initEvent(types[i], true, true);
                    ev.key = 'Escape';
                    ev.keyCode = 27;
                    ev.which = 27;
                  }
                  (target || document).dispatchEvent(ev);
                }
              }
              function dispatchOutsidePress() {
                // Menus that ignore a synthetic Escape usually close on
                // a press outside them; the root element is outside.
                var types = ['pointerdown', 'mousedown'];
                for (var i = 0; i < types.length; i++) {
                  var ev;
                  try {
                    ev = new MouseEvent(types[i],
                      {bubbles: true, cancelable: true});
                  } catch (e) {
                    ev = document.createEvent('Event');
                    ev.initEvent(types[i], true, true);
                  }
                  document.documentElement.dispatchEvent(ev);
                }
              }
              function stepFocus(dir) {
                // Stepping means the virtual cursor is in charge: blur
                // any real focus a click/page left behind first, or its
                // blue ring stays parked while orange moves.
                clearRealFocus();
                // An open page menu/modal traps stepping inside
                // itself: the cursor must not wander onto the page
                // behind it (and a cursor left on the trigger steps
                // in, not onward through the background).
                var menu = openMenu();
                var list = focusables(menu);
                if (!list.length) return false;
                var cur = liveCursor();
                if (menu && cur && !menu.contains(cur)) cur = null;
                var idx = cur ? list.indexOf(cur) : -1;
                if (idx < 0 && cur && !menu &&
                    cur.compareDocumentPosition) {
                  // The cursor can sit on a whole message (after a
                  // Next/Previous message jump), which is not itself
                  // a stepping stop. Step relative to where that
                  // message is in the page instead of restarting
                  // from the first/last stop: Right lands on the
                  // message's first button/link, Left on the stop
                  // just before the message.
                  var near = null;
                  for (var k = 0; k < list.length; k++) {
                    var pos = cur.compareDocumentPosition(list[k]);
                    if (dir > 0 && (pos & 4)) { near = list[k]; break; }
                    if (dir < 0 && (pos & 2)) near = list[k];
                  }
                  if (near) { mark(near); return true; }
                }
                if (idx < 0) {
                  mark(dir > 0 ? list[0] : list[list.length - 1]);
                } else {
                  mark(list[(idx + dir + list.length) % list.length]);
                }
                return true;
              }
              // Scrollable containers, largest first. With a scope (an
              // open menu/modal) only that element and its descendants
              // count, and a shorter box qualifies: a menu list is
              // rarely 200px tall, but it is still what Up/Down must
              // move, never the chat behind it.
              function scrollCandidates(scope) {
                var cands = [];
                var minHeight = scope ? 80 : 200;
                if (scope) {
                  if (scope.scrollHeight > scope.clientHeight + 40 &&
                      scope.clientHeight > minHeight) cands.push(scope);
                } else {
                  var root = document.scrollingElement ||
                    document.documentElement;
                  if (root) cands.push(root);
                }
                var divs = (scope || document).querySelectorAll('main,div');
                for (var i = 0; i < divs.length; i++) {
                  var el = divs[i];
                  if (el.scrollHeight > el.clientHeight + 40 &&
                      el.clientHeight > minHeight) {
                    cands.push(el);
                  }
                }
                cands.sort(function (a, b) {
                  return (b.clientWidth * b.clientHeight) -
                    (a.clientWidth * a.clientHeight);
                });
                return cands;
              }
              function scrollWithin(scope, dir, edge, percent) {
                // Percent of the visible height one press moves;
                // anything unusable keeps the old fixed 65% step.
                var step = (typeof percent === 'number' &&
                  isFinite(percent) && percent >= 10 &&
                  percent <= 100) ? percent / 100 : 0.65;
                var cands = scrollCandidates(scope);
                for (var j = 0; j < cands.length; j++) {
                  var c = cands[j];
                  var max = c.scrollHeight - c.clientHeight;
                  if (max <= 0) continue;
                  if (!edge) {
                    if (dir > 0 && c.scrollTop >= max - 2) continue;
                    if (dir < 0 && c.scrollTop <= 2) continue;
                    c.scrollTop = Math.max(0, Math.min(max,
                      c.scrollTop + dir * Math.round(c.clientHeight *
                      step)));
                  } else {
                    c.scrollTop = dir > 0 ? max : 0;
                  }
                  return true;
                }
                return false;
              }
              // Land on an element's start: scrollIntoView aligns to
              // the very top, under the page's sticky header, so nudge
              // the chat's own scroller back until the start clears it.
              // The scroller is the smallest scrollable box containing
              // the target that actually moved. Orange owns the target.
              function landOnStart(target) {
                clearStrayFocus();
                try {
                  target.scrollIntoView(
                    {block: 'start', inline: 'nearest',
                     behavior: 'instant'});
                } catch (e) {
                  try {
                    target.scrollIntoView(
                      {block: 'start', inline: 'nearest'});
                  } catch (e2) {}
                }
                var cands = scrollCandidates(null);
                var scroller = null;
                for (var c = 0; c < cands.length; c++) {
                  var box = cands[c];
                  if (box.scrollTop > 0 && box.contains &&
                      box.contains(target) &&
                      (!scroller ||
                       box.clientWidth * box.clientHeight <
                         scroller.clientWidth * scroller.clientHeight)) {
                    scroller = box;
                  }
                }
                if (scroller) {
                  scroller.scrollTop =
                    Math.max(0, scroller.scrollTop - 64);
                }
                clearRealFocus();
                mark(target, true);
              }
              // The chat's own scroller for a marked place: the
              // smallest scrollable box containing the message, the
              // same choice landOnStart makes, so marking and
              // returning read and restore the same scroll position.
              function placeScroller(target) {
                var cands = scrollCandidates(null);
                var best = null;
                for (var c = 0; c < cands.length; c++) {
                  var box = cands[c];
                  if (box.contains && box.contains(target) &&
                      (!best ||
                       box.clientWidth * box.clientHeight <
                         best.clientWidth * best.clientHeight)) {
                    best = box;
                  }
                }
                return best || cands[0] || null;
              }
              function placeMessages() {
                var els = document.querySelectorAll(
                  '[data-message-author-role]');
                var msgs = [];
                for (var i = 0; i < els.length; i++) {
                  if (visible(els[i])) msgs.push(els[i]);
                }
                return msgs;
              }
              // The page's search-chats box. Inside an open dialog any
              // search-ish field counts (its placeholder may just say
              // "Search"); loose in the page it must name chats/
              // conversations/history, so an unrelated search box (or
              // the composer) is never taken for it.
              function searchField(scope) {
                var els = (scope || document).querySelectorAll(
                  'input,textarea,[contenteditable="true"]');
                for (var i = 0; i < els.length; i++) {
                  var el = els[i];
                  if (el.disabled || !visible(el) || !isEditable(el)) continue;
                  if (el.id === 'prompt-textarea') continue;
                  var label = ((el.getAttribute('placeholder') || '') + ' ' +
                    (el.getAttribute('aria-label') || '') + ' ' +
                    (el.getAttribute('title') || '')).toLowerCase()
                    .replace(/\s+/g, ' ').trim();
                  var type = (el.type || '').toLowerCase();
                  if (scope) {
                    if (type === 'search' || /\bsearch\b/.test(label)) return el;
                  } else if (/search[^.]{0,24}(chats|conversations|history)/.test(label) ||
                      /(chats|conversations|history)[^.]{0,24}search/.test(label)) {
                    return el;
                  }
                }
                return null;
              }
              window.__flipgpt = {
                version: VERSION,
                backState: function () {
                  var parts = [];
                  var menu = openMenu();
                  if (menu) parts.push('menu');
                  var editing = this.isEditing();
                  if (editing) parts.push('editing');
                  // Typing in a field inside the open menu/modal
                  // (search-chats box): Back pauses typing first so
                  // the results can be stepped to, instead of closing
                  // the whole dialog and losing the query.
                  if (menu && editing && document.activeElement &&
                      menu.contains(document.activeElement)) {
                    parts.push('menu-editing');
                  }
                  // A paused unsent message: Back must ask before it
                  // walks history or exits. Only the composer counts,
                  // and only when neither a page menu nor live typing
                  // owns Back first, so a sign-in field or a modal's
                  // box can never trigger the confirm.
                  if (!menu && !editing) {
                    var box = composer();
                    var count = box ? draftTextLength(box) : 0;
                    if (count > 0) parts.push('draft:' + count);
                  }
                  return parts.join(',');
                },
                hasOpenMenu: function () {
                  if (openMenu()) return true;
                  if (lastDismissedMenu) {
                    settleDismissed(lastDismissedMenu);
                    lastDismissedMenu = null;
                  }
                  return false;
                },
                dismissOpenMenu: function () {
                  var m = openMenu();
                  if (!m) return 'none';
                  lastDismissedMenu = m;
                  dispatchEscape(realFocus() || cursor || document.body);
                  if (menuClosed(m)) {
                    settleDismissed(m);
                    lastDismissedMenu = null;
                    return 'closed';
                  }
                  dispatchOutsidePress();
                  if (menuClosed(m)) {
                    settleDismissed(m);
                    lastDismissedMenu = null;
                    return 'closed';
                  }
                  // May still close a frame later; the caller rechecks
                  // hasOpenMenu() and falls through if it never does.
                  return 'pending';
                },
                isEditing: function () {
                  var a = document.activeElement;
                  if (!isEditable(a)) return false;
                  // Sync ownership even if the page focused the field
                  // itself: real focus showing means orange must not.
                  cursor = a;
                  unmark();
                  return true;
                },
                blurEditing: function () {
                  var el = document.activeElement;
                  if (!isEditable(el)) return false;
                  el.blur();
                  // Typing paused: orange resumes on the same field, so
                  // Left/Right stepping continues from where typing was.
                  mark(el, true);
                  return true;
                },
                focusFirstEditable: function () {
                  var modal = openModal();
                  var el = null;
                  if (modal) {
                    // A modal (sign-in, share) owns typing: its first
                    // field, never the composer behind it. No field in
                    // the modal means no typing target at all.
                    var inside = focusables(modal);
                    for (var j = 0; j < inside.length; j++) {
                      if (isEditable(inside[j])) { el = inside[j]; break; }
                    }
                  } else {
                    el = composer();
                    if (!el) {
                      var list = focusables();
                      for (var i = 0; i < list.length; i++) {
                        if (isEditable(list[i])) { el = list[i]; break; }
                      }
                    }
                  }
                  if (!el) return false;
                  handOff(el);
                  return true;
                },
                insertText: insertText,
                insertStarter: insertStarter,
                insertLineBreak: insertLineBreak,
                deleteBackward: deleteBackward,
                draftLength: draftLength,
                draftText: draftText,
                clearDraft: clearDraft,
                deleteLastWord: deleteLastWord,
                undoTyping: undoTyping,
                redoTyping: redoTyping,
                caretEdge: caretEdge,
                replaceLast: function (s) {
                  deleteBackward();
                  return insertText(s);
                },
                scrollPage: function (dir, percent) {
                  // Up/Down is the natural direction for a vertical
                  // page menu/modal, and it was the last leak out of
                  // one: it scrolled the chat behind the menu while
                  // Left/Right, Center, typing and Back were already
                  // trapped inside. With a menu/modal up, Up/Down
                  // steps its items like Left/Right does; a menu with
                  // no stops (a reading dialog) scrolls itself.
                  var menu = openMenu();
                  if (menu) {
                    if (focusables(menu).length) return stepFocus(dir);
                    clearStrayFocus();
                    return scrollWithin(menu, dir, false, percent);
                  }
                  clearStrayFocus();
                  return scrollWithin(null, dir, false, percent);
                },
                scrollEdge: function (dir) {
                  // Jump to latest/top must not scroll the page
                  // behind an open menu/modal either: inside one it
                  // lands on the first/last item, or scrolls the
                  // menu itself to its end when it has no stops.
                  var menu = openMenu();
                  if (menu) {
                    var list = focusables(menu);
                    if (list.length) {
                      clearRealFocus();
                      mark(dir > 0 ? list[list.length - 1] : list[0]);
                      return true;
                    }
                    clearStrayFocus();
                    return scrollWithin(menu, dir, true);
                  }
                  clearStrayFocus();
                  return scrollWithin(null, dir, true);
                },
                whereAmI: function () {
                  // Orientation without moving anything: which
                  // message is at the reading line, whose turn it
                  // is, the section heading above that line, and
                  // how far through the chat the scroller sits.
                  // The highlighted message wins only while it is
                  // actually on screen — a stale off-screen cursor
                  // must not claim a place the user is not looking
                  // at (same rule as Mark this place). A page menu
                  // or typing owns the screen first, like the jumps.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var msgs = placeMessages();
                  if (!msgs.length) return 'none';
                  var anchor = 72;
                  var idx = -1;
                  if (cursor) {
                    for (var c = 0; c < msgs.length; c++) {
                      if (msgs[c] === cursor ||
                          (msgs[c].contains && msgs[c].contains(cursor))) {
                        var cr = msgs[c].getBoundingClientRect();
                        if (cr.bottom > 0 &&
                            cr.top < window.innerHeight) idx = c;
                        break;
                      }
                    }
                  }
                  if (idx < 0) {
                    for (var i = 0; i < msgs.length; i++) {
                      var r = msgs[i].getBoundingClientRect();
                      if (r.top <= anchor && r.bottom > anchor) {
                        idx = i; break;
                      }
                      if (r.top > anchor) {
                        idx = i > 0 ? i - 1 : i; break;
                      }
                    }
                    if (idx < 0) idx = msgs.length - 1;
                  }
                  var msg = msgs[idx];
                  var role = (msg.getAttribute(
                    'data-message-author-role') || '').toLowerCase();
                  if (role !== 'user' && role !== 'assistant') {
                    role = 'other';
                  }
                  var heading = '';
                  var heads = msg.querySelectorAll(
                    'h1,h2,h3,h4,[role="heading"]');
                  for (var h = 0; h < heads.length; h++) {
                    if (!visible(heads[h])) continue;
                    if (heads[h].getBoundingClientRect().top >
                        anchor + 8) break;
                    var text = (heads[h].innerText ||
                      heads[h].textContent || '')
                      .replace(/\s+/g, ' ').trim();
                    if (text) heading = text;
                  }
                  if (heading.length > 80) {
                    heading = heading.slice(0, 80).trim();
                  }
                  var percent = -1;
                  var scroller = placeScroller(msg);
                  if (scroller) {
                    var max = scroller.scrollHeight -
                      scroller.clientHeight;
                    if (max > 40) {
                      percent = Math.round(
                        100 * scroller.scrollTop / max);
                      if (percent < 0) percent = 0;
                      if (percent > 100) percent = 100;
                    }
                  }
                  return (idx + 1) + '/' + msgs.length + '|' + role +
                    '|' + percent + '\n' + heading;
                },
                jumpMessage: function (dir) {
                  // Message-to-message reading: land on the start of
                  // the next/previous turn instead of paging part of
                  // a screen at a time through a long reply. A page
                  // menu/modal or typing owns the screen first —
                  // jumping must never scroll the chat behind either.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role]');
                  var msgs = [];
                  for (var i = 0; i < els.length; i++) {
                    if (visible(els[i])) msgs.push(els[i]);
                  }
                  if (!msgs.length) return 'none';
                  // The anchor sits just under the page's sticky
                  // header. Next is the first message starting below
                  // it; Previous is the last starting above it, so
                  // mid-message Previous first returns to that
                  // message's own start, and a message already
                  // aligned at the anchor steps to its neighbour.
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < msgs.length; n++) {
                      if (msgs[n].getBoundingClientRect().top >
                          anchor + 8) { target = msgs[n]; idx = n; break; }
                    }
                    if (!target) return 'last';
                  } else {
                    // The highlighted message already sitting at the
                    // anchor (the scroller could not nudge the full
                    // header height, so it landed above it) must not
                    // be picked again, or Previous would re-land on
                    // it forever instead of stepping to its neighbour.
                    var skip = -1;
                    for (var s = 0; s < msgs.length; s++) {
                      var stop = msgs[s].getBoundingClientRect().top;
                      if (msgs[s] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s;
                    }
                    for (var p = msgs.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (msgs[p].getBoundingClientRect().top <
                          anchor - 8) { target = msgs[p]; idx = p; break; }
                    }
                    if (!target) return 'first';
                  }
                  // Orange owns the whole message; Center/Right step
                  // into it from here (see activate/stepFocus).
                  landOnStart(target);
                  return (idx + 1) + '/' + msgs.length;
                },
                jumpMessageTo: function (number) {
                  // Straight to message N (1 is the first): stepping
                  // turn by turn through a long chat is dozens of
                  // menu trips. Same guards and landing as
                  // jumpMessage; a number past the end lands on the
                  // last message and flags it so the toast can say
                  // the number was past the end, not pretend it hit.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role]');
                  var msgs = [];
                  for (var i = 0; i < els.length; i++) {
                    if (visible(els[i])) msgs.push(els[i]);
                  }
                  if (!msgs.length) return 'none';
                  var idx = Math.min(
                    Math.max(number, 1), msgs.length) - 1;
                  landOnStart(msgs[idx]);
                  return (idx + 1) + '/' + msgs.length +
                    (number > msgs.length ? '|last' : '');
                },
                jumpHeading: function (dir) {
                  // Section-to-section reading inside a long reply:
                  // headings are the reply's own signposts, but
                  // reaching the next one meant paging screen by
                  // screen. Only headings inside a message count —
                  // page chrome (sidebar, dialogs) is not a section
                  // of the conversation. Same anchor rule as
                  // jumpMessage: Previous mid-section first returns
                  // to that section's heading.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role] h1,' +
                    '[data-message-author-role] h2,' +
                    '[data-message-author-role] h3,' +
                    '[data-message-author-role] h4,' +
                    '[data-message-author-role] [role="heading"]');
                  var heads = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!visible(el)) continue;
                    var text = (el.innerText || el.textContent || '')
                      .replace(/\s+/g, ' ').trim();
                    if (!text) continue;
                    // A heading nested inside another matched heading
                    // is the same signpost twice.
                    var nested = false;
                    for (var j = 0; j < heads.length; j++) {
                      if (heads[j].contains && heads[j].contains(el)) {
                        nested = true; break;
                      }
                    }
                    if (!nested) heads.push(el);
                  }
                  if (!heads.length) return 'none';
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < heads.length; n++) {
                      if (heads[n].getBoundingClientRect().top >
                          anchor + 8) { target = heads[n]; idx = n; break; }
                    }
                    if (!target) return 'last';
                  } else {
                    // Same trap as jumpMessage: the highlighted
                    // heading already at the anchor must not be
                    // picked again by Previous.
                    var skip = -1;
                    for (var s = 0; s < heads.length; s++) {
                      var stop = heads[s].getBoundingClientRect().top;
                      if (heads[s] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s;
                    }
                    for (var p = heads.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (heads[p].getBoundingClientRect().top <
                          anchor - 8) { target = heads[p]; idx = p; break; }
                    }
                    if (!target) return 'first';
                  }
                  landOnStart(target);
                  var title = (target.innerText || target.textContent || '')
                    .replace(/\s+/g, ' ').trim();
                  if (title.length > 80) title = title.slice(0, 80) + '...';
                  return (idx + 1) + '/' + heads.length + '\n' + title;
                },
                jumpCodeBlock: function (dir) {
                  // Block-to-block reading: Copy code block takes the
                  // highlighted block, but landing on a specific older
                  // one meant paging through the thread. Only blocks
                  // inside a message count, blank ones are skipped,
                  // and the anchor rule matches jumpHeading: Previous
                  // mid-block first returns to that block's start.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role] pre');
                  var blocks = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!visible(el)) continue;
                    var code = el.querySelector ?
                      el.querySelector('code') : null;
                    var text = ((code || el).textContent || '').trim();
                    if (!text) continue;
                    var nested = false;
                    for (var j = 0; j < blocks.length; j++) {
                      if (blocks[j].contains &&
                          blocks[j].contains(el)) {
                        nested = true; break;
                      }
                    }
                    if (!nested) blocks.push(el);
                  }
                  if (!blocks.length) return 'none';
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < blocks.length; n++) {
                      if (blocks[n].getBoundingClientRect().top >
                          anchor + 8) { target = blocks[n]; idx = n; break; }
                    }
                    if (!target) return 'last';
                  } else {
                    var skip = -1;
                    for (var s2 = 0; s2 < blocks.length; s2++) {
                      var stop = blocks[s2].getBoundingClientRect().top;
                      if (blocks[s2] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s2;
                    }
                    for (var p = blocks.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (blocks[p].getBoundingClientRect().top <
                          anchor - 8) { target = blocks[p]; idx = p; break; }
                    }
                    if (!target) return 'first';
                  }
                  landOnStart(target);
                  var tcode = target.querySelector ?
                    target.querySelector('code') : null;
                  var first = ((tcode || target).textContent || '')
                    .split('\n').map(function (ln) {
                      return ln.replace(/\s+/g, ' ').trim();
                    }).filter(function (ln) { return ln; })[0] || '';
                  if (first.length > 60) {
                    first = first.slice(0, 60) + '...';
                  }
                  return (idx + 1) + '/' + blocks.length + '\n' + first;
                },
                jumpTable: function (dir) {
                  // Table-to-table reading: Copy table takes the
                  // highlighted table, but landing on a specific
                  // older one meant paging through the thread. Only
                  // tables inside a message count, blank and nested
                  // ones are skipped, and the anchor rule matches
                  // jumpCodeBlock: Previous mid-table first returns
                  // to that table's start.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role] table');
                  var tables = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!visible(el)) continue;
                    if (!(el.textContent || '').trim()) continue;
                    var nested = false;
                    for (var j = 0; j < tables.length; j++) {
                      if (tables[j].contains &&
                          tables[j].contains(el)) {
                        nested = true; break;
                      }
                    }
                    if (!nested) tables.push(el);
                  }
                  if (!tables.length) return 'none';
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < tables.length; n++) {
                      if (tables[n].getBoundingClientRect().top >
                          anchor + 8) { target = tables[n]; idx = n; break; }
                    }
                    if (!target) return 'last';
                  } else {
                    var skip = -1;
                    for (var s2 = 0; s2 < tables.length; s2++) {
                      var stop = tables[s2].getBoundingClientRect().top;
                      if (tables[s2] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s2;
                    }
                    for (var p = tables.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (tables[p].getBoundingClientRect().top <
                          anchor - 8) { target = tables[p]; idx = p; break; }
                    }
                    if (!target) return 'first';
                  }
                  landOnStart(target);
                  var title = '';
                  var row = target.querySelector ?
                    target.querySelector('tr') : null;
                  if (row && row.querySelectorAll) {
                    var cells = row.querySelectorAll('th,td');
                    var vals = [];
                    for (var c = 0; c < cells.length; c++) {
                      var v = (cells[c].textContent || '')
                        .replace(/\s+/g, ' ').trim();
                      if (v) vals.push(v);
                    }
                    title = vals.join(' | ');
                  }
                  if (!title) {
                    title = (target.textContent || '')
                      .replace(/\s+/g, ' ').trim();
                  }
                  if (title.length > 60) {
                    title = title.slice(0, 60) + '...';
                  }
                  return (idx + 1) + '/' + tables.length + '\n' + title;
                },
                jumpLink: function (dir) {
                  // Link-to-link reading: citations in a reply are
                  // Left/Right stops among every button in the
                  // thread, and Copy highlighted link needs the
                  // cursor already on one. Only links inside a
                  // message count (drawer/header links are chrome,
                  // not sources), with the same address rules as
                  // highlightedLink — script/data addresses are
                  // page machinery. Anchor rule matches jumpTable:
                  // Previous mid-thread first returns to the link
                  // above the reading line.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role] a[href]');
                  var links = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!visible(el)) continue;
                    if (!/^(https?|mailto|tel):/i.test(
                        String(el.href || ''))) continue;
                    links.push(el);
                  }
                  if (!links.length) return 'none';
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < links.length; n++) {
                      if (links[n].getBoundingClientRect().top >
                          anchor + 8) { target = links[n]; idx = n; break; }
                    }
                    if (!target) return 'last';
                  } else {
                    var skip = -1;
                    for (var s2 = 0; s2 < links.length; s2++) {
                      var stop = links[s2].getBoundingClientRect().top;
                      if (links[s2] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s2;
                    }
                    for (var p = links.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (links[p].getBoundingClientRect().top <
                          anchor - 8) { target = links[p]; idx = p; break; }
                    }
                    if (!target) return 'first';
                  }
                  landOnStart(target);
                  var title = (target.innerText ||
                    target.textContent || '').replace(/\s+/g, ' ').trim();
                  if (!title && target.getAttribute) {
                    title = (target.getAttribute('aria-label') ||
                      target.getAttribute('title') || '')
                      .replace(/\s+/g, ' ').trim();
                  }
                  if (!title) title = String(target.href || '');
                  if (title.length > 60) {
                    title = title.slice(0, 60) + '...';
                  }
                  return (idx + 1) + '/' + links.length + '\n' + title;
                },
                jumpImage: function (dir) {
                  // Picture-to-picture reading: Image actions takes
                  // the highlighted picture or the largest on screen,
                  // so a specific older picture meant paging to it.
                  // Only pictures inside a message count (avatars and
                  // chrome are not content), tiny icons/spacers are
                  // skipped, and the anchor rule matches jumpLink.
                  // Center on the landed picture opens share/save for
                  // exactly that one.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role] img');
                  var imgs = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!visible(el) || !imageSrc(el)) continue;
                    var r = el.getBoundingClientRect();
                    if (Math.max(r.width, r.height) < 64 ||
                        Math.min(r.width, r.height) < 24) continue;
                    imgs.push(el);
                  }
                  if (!imgs.length) return 'none';
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < imgs.length; n++) {
                      if (imgs[n].getBoundingClientRect().top >
                          anchor + 8) { target = imgs[n]; idx = n; break; }
                    }
                    if (!target) return 'last';
                  } else {
                    var skip = -1;
                    for (var s2 = 0; s2 < imgs.length; s2++) {
                      var stop = imgs[s2].getBoundingClientRect().top;
                      if (imgs[s2] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s2;
                    }
                    for (var p = imgs.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (imgs[p].getBoundingClientRect().top <
                          anchor - 8) { target = imgs[p]; idx = p; break; }
                    }
                    if (!target) return 'first';
                  }
                  landOnStart(target);
                  var title = '';
                  if (target.getAttribute) {
                    title = (target.getAttribute('alt') ||
                      target.getAttribute('aria-label') ||
                      target.getAttribute('title') || '')
                      .replace(/\s+/g, ' ').trim();
                  }
                  if (title.length > 60) {
                    title = title.slice(0, 60) + '...';
                  }
                  return (idx + 1) + '/' + imgs.length + '\n' + title;
                },
                jumpList: function (dir) {
                  // List-to-list reading: steps and options in a reply
                  // are lists, but a specific older one meant paging
                  // through the thread, and Copy list needs the cursor
                  // on the right one. Only lists inside a message
                  // count (drawer/navigation lists are chrome), a
                  // nested list is part of its parent list rather
                  // than its own stop, blank lists are skipped, and
                  // the anchor rule matches jumpImage.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role] ul, ' +
                    '[data-message-author-role] ol');
                  var lists = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!visible(el)) continue;
                    if (!(el.textContent || '').trim()) continue;
                    var nested = false;
                    for (var j = 0; j < lists.length; j++) {
                      if (lists[j].contains &&
                          lists[j].contains(el)) {
                        nested = true; break;
                      }
                    }
                    if (!nested) lists.push(el);
                  }
                  if (!lists.length) return 'none';
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < lists.length; n++) {
                      if (lists[n].getBoundingClientRect().top >
                          anchor + 8) { target = lists[n]; idx = n; break; }
                    }
                    if (!target) return 'last';
                  } else {
                    var skip = -1;
                    for (var s2 = 0; s2 < lists.length; s2++) {
                      var stop = lists[s2].getBoundingClientRect().top;
                      if (lists[s2] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s2;
                    }
                    for (var p = lists.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (lists[p].getBoundingClientRect().top <
                          anchor - 8) { target = lists[p]; idx = p; break; }
                    }
                    if (!target) return 'first';
                  }
                  landOnStart(target);
                  var firstItem = target.querySelector ?
                    target.querySelector('li') : null;
                  var title = ((firstItem || target).innerText ||
                    (firstItem || target).textContent || '')
                    .replace(/\s+/g, ' ').trim();
                  if (title.length > 60) {
                    title = title.slice(0, 60) + '...';
                  }
                  return (idx + 1) + '/' + lists.length + '\n' + title;
                },
                jumpQuote: function (dir) {
                  // Quote-to-quote reading: a quoted passage is
                  // where a reply cites its source, but a specific
                  // older one meant paging through the thread, and
                  // Copy quote needs the cursor on the right one.
                  // Only quotes inside a message count, a quote
                  // inside a quote is part of the outer one rather
                  // than its own stop, blank quotes are skipped,
                  // and the anchor rule matches jumpList.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role] blockquote');
                  var quotes = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!visible(el)) continue;
                    if (!(el.textContent || '').trim()) continue;
                    var nested = false;
                    for (var j = 0; j < quotes.length; j++) {
                      if (quotes[j].contains &&
                          quotes[j].contains(el)) {
                        nested = true; break;
                      }
                    }
                    if (!nested) quotes.push(el);
                  }
                  if (!quotes.length) return 'none';
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < quotes.length; n++) {
                      if (quotes[n].getBoundingClientRect().top >
                          anchor + 8) { target = quotes[n]; idx = n; break; }
                    }
                    if (!target) return 'last';
                  } else {
                    var skip = -1;
                    for (var s2 = 0; s2 < quotes.length; s2++) {
                      var stop = quotes[s2].getBoundingClientRect().top;
                      if (quotes[s2] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s2;
                    }
                    for (var p = quotes.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (quotes[p].getBoundingClientRect().top <
                          anchor - 8) { target = quotes[p]; idx = p; break; }
                    }
                    if (!target) return 'first';
                  }
                  landOnStart(target);
                  var title = (target.innerText ||
                    target.textContent || '')
                    .replace(/\s+/g, ' ').trim();
                  if (title.length > 60) {
                    title = title.slice(0, 60) + '...';
                  }
                  return (idx + 1) + '/' + quotes.length + '\n' + title;
                },
                jumpParagraph: function (dir) {
                  // Paragraph-to-paragraph reading: prose is most
                  // of a long reply, yet it was the one element
                  // with no jump. Only paragraphs inside a message
                  // count, and one inside a list, quote or table
                  // belongs to that stop instead of doubling as a
                  // paragraph stop. Blank paragraphs are skipped
                  // and the anchor rule matches jumpQuote.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  var els = document.querySelectorAll(
                    '[data-message-author-role] p');
                  var paras = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!visible(el)) continue;
                    if (!(el.textContent || '').trim()) continue;
                    var host = el.parentElement;
                    var nested = false;
                    while (host) {
                      var tag = (host.tagName || '').toLowerCase();
                      if (tag === 'li' || tag === 'blockquote' ||
                          tag === 'table' || tag === 'pre') {
                        nested = true; break;
                      }
                      if (host.getAttribute &&
                          host.getAttribute('data-message-author-role')) {
                        break;
                      }
                      host = host.parentElement;
                    }
                    if (!nested) paras.push(el);
                  }
                  if (!paras.length) return 'none';
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < paras.length; n++) {
                      if (paras[n].getBoundingClientRect().top >
                          anchor + 8) { target = paras[n]; idx = n; break; }
                    }
                    if (!target) return 'last';
                  } else {
                    var skip = -1;
                    for (var s2 = 0; s2 < paras.length; s2++) {
                      var stop = paras[s2].getBoundingClientRect().top;
                      if (paras[s2] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s2;
                    }
                    for (var p = paras.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (paras[p].getBoundingClientRect().top <
                          anchor - 8) { target = paras[p]; idx = p; break; }
                    }
                    if (!target) return 'first';
                  }
                  landOnStart(target);
                  var title = (target.innerText ||
                    target.textContent || '')
                    .replace(/\s+/g, ' ').trim();
                  if (title.length > 60) {
                    title = title.slice(0, 60) + '...';
                  }
                  return (idx + 1) + '/' + paras.length + '\n' + title;
                },
                jumpFormula: function (dir) {
                  // Formula-to-formula reading: the maths could
                  // be copied or read aloud, but a specific older
                  // formula meant paging through the thread, and
                  // those actions take the highlighted one. Only
                  // formulas inside a message count, a MathML
                  // element inside a KaTeX block is that same
                  // formula rather than its own stop, and the
                  // anchor rule matches jumpParagraph. The toast
                  // names the LaTeX source, not the rendered
                  // symbols.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  function texOf(el) {
                    var ann = el.querySelector ?
                      el.querySelector(
                        'annotation[encoding="application/x-tex"]') :
                      null;
                    var tex = ann ? (ann.textContent || '') : '';
                    if (!tex && el.getAttribute) {
                      tex = el.getAttribute('alttext') || '';
                    }
                    return tex.replace(/\s+/g, ' ').trim();
                  }
                  var els = document.querySelectorAll(
                    '[data-message-author-role] .katex,' +
                    '[data-message-author-role] math[alttext]');
                  var formulas = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!visible(el)) continue;
                    if (!texOf(el) &&
                        !(el.textContent || '').trim()) continue;
                    var host = el.parentElement;
                    var insideKatex = false;
                    while (host) {
                      var cls = ' ' + (host.className || '') + ' ';
                      if (cls.indexOf(' katex ') >= 0) {
                        insideKatex = true; break;
                      }
                      if (host.getAttribute &&
                          host.getAttribute(
                            'data-message-author-role')) break;
                      host = host.parentElement;
                    }
                    if (!insideKatex) formulas.push(el);
                  }
                  if (!formulas.length) return 'none';
                  var anchor = 72;
                  var target = null, idx = -1;
                  if (dir > 0) {
                    for (var n = 0; n < formulas.length; n++) {
                      if (formulas[n].getBoundingClientRect().top >
                          anchor + 8) {
                        target = formulas[n]; idx = n; break;
                      }
                    }
                    if (!target) return 'last';
                  } else {
                    var skip = -1;
                    for (var s2 = 0; s2 < formulas.length; s2++) {
                      var stop =
                        formulas[s2].getBoundingClientRect().top;
                      if (formulas[s2] === cursor && stop >= -8 &&
                          stop <= anchor + 8) skip = s2;
                    }
                    for (var p = formulas.length - 1; p >= 0; p--) {
                      if (p === skip) continue;
                      if (formulas[p].getBoundingClientRect().top <
                          anchor - 8) {
                        target = formulas[p]; idx = p; break;
                      }
                    }
                    if (!target) return 'first';
                  }
                  landOnStart(target);
                  var title = texOf(target);
                  if (title.length > 60) {
                    title = title.slice(0, 60) + '...';
                  }
                  return (idx + 1) + '/' + formulas.length +
                    '\n' + title;
                },
                markPlace: function () {
                  // Remember this screenful before jumping away:
                  // the message at the reading line (or the one the
                  // orange cursor is on/inside) plus the chat
                  // scroller's position, for this page only.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) {
                    return 'editing';
                  }
                  var msgs = placeMessages();
                  if (!msgs.length) return 'none';
                  var idx = -1;
                  if (cursor) {
                    for (var i = 0; i < msgs.length; i++) {
                      if (msgs[i] === cursor ||
                          (msgs[i].contains &&
                           msgs[i].contains(cursor))) {
                        // Only while that message is on screen:
                        // scrolling away leaves the cursor behind,
                        // and marking must take the screenful being
                        // read, not the stale highlight.
                        var cr = msgs[i].getBoundingClientRect();
                        if (cr.bottom > 72 &&
                            cr.top < window.innerHeight) idx = i;
                        break;
                      }
                    }
                  }
                  if (idx < 0) {
                    for (var n = 0; n < msgs.length; n++) {
                      var r = msgs[n].getBoundingClientRect();
                      if (r.bottom > 72) { idx = n; break; }
                    }
                  }
                  if (idx < 0) idx = msgs.length - 1;
                  var scroller = placeScroller(msgs[idx]);
                  markedPlace = {
                    path: window.location.pathname,
                    index: idx,
                    top: scroller ? scroller.scrollTop : 0,
                    height: scroller ? scroller.scrollHeight : 0
                  };
                  return (idx + 1) + '/' + msgs.length;
                },
                returnToMarkedPlace: function () {
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) {
                    return 'editing';
                  }
                  if (!markedPlace) return 'nomark';
                  if (markedPlace.path !==
                      window.location.pathname) return 'other';
                  var msgs = placeMessages();
                  if (!msgs.length) return 'none';
                  var idx = Math.min(
                    markedPlace.index, msgs.length - 1);
                  var scroller = placeScroller(msgs[idx]);
                  if (scroller && markedPlace.height > 0) {
                    // The thread may have grown since marking (a
                    // new reply below); scale by height so the same
                    // screenful lands, not the same pixel count.
                    scroller.scrollTop = markedPlace.top *
                      (scroller.scrollHeight / markedPlace.height);
                    clearStrayFocus();
                    clearRealFocus();
                    mark(msgs[idx], true);
                  } else {
                    landOnStart(msgs[idx]);
                  }
                  return (idx + 1) + '/' + msgs.length;
                },
                setCalmMotion: function (on) {
                  calmMotion = !!on;
                  ensureStyle();
                  return calmMotion;
                },
                setLineSpacing: function (percent) {
                  // Whitelist only, same as the highlight color:
                  // the value comes from a fixed in-app list.
                  if ([0, 160, 190].indexOf(percent) >= 0) {
                    lineSpacing = percent;
                  }
                  ensureStyle();
                  return lineSpacing;
                },
                setUnderlineLinks: function (on) {
                  underlineLinks = !!on;
                  ensureStyle();
                  return underlineLinks;
                },
                setWrapCodeLines: function (on) {
                  wrapCodeLines = !!on;
                  ensureStyle();
                  return wrapCodeLines;
                },
                setBoldMessageText: function (on) {
                  boldMessageText = !!on;
                  ensureStyle();
                  return boldMessageText;
                },
                setFitTables: function (on) {
                  fitTables = !!on;
                  ensureStyle();
                  return fitTables;
                },
                setFitPictures: function (on) {
                  fitPictures = !!on;
                  ensureStyle();
                  return fitPictures;
                },
                setSpaceParagraphs: function (on) {
                  spaceParagraphs = !!on;
                  ensureStyle();
                  return spaceParagraphs;
                },
                setOutlineMessages: function (on) {
                  outlineMessages = !!on;
                  ensureStyle();
                  return outlineMessages;
                },
                setBiggerCodeText: function (on) {
                  biggerCodeText = !!on;
                  ensureStyle();
                  return biggerCodeText;
                },
                setWidenMessages: function (on) {
                  widenMessages = !!on;
                  ensureStyle();
                  return widenMessages;
                },
                setFoldLongWords: function (on) {
                  foldLongWords = !!on;
                  ensureStyle();
                  return foldLongWords;
                },
                setHidePageHeader: function (on) {
                  hidePageHeader = !!on;
                  ensureStyle();
                  return hidePageHeader;
                },
                setDimPictures: function (on) {
                  dimPictures = !!on;
                  ensureStyle();
                  return dimPictures;
                },
                setShadeReplies: function (on) {
                  shadeReplies = !!on;
                  ensureStyle();
                  return shadeReplies;
                },
                setBiggerHeadings: function (on) {
                  biggerHeadings = !!on;
                  ensureStyle();
                  return biggerHeadings;
                },
                setShadeTableHeadings: function (on) {
                  shadeTableHeadings = !!on;
                  ensureStyle();
                  return shadeTableHeadings;
                },
                setStripeTableRows: function (on) {
                  stripeTableRows = !!on;
                  ensureStyle();
                  return stripeTableRows;
                },
                setStickyTableHeadings: function (on) {
                  stickyTableHeadings = !!on;
                  ensureStyle();
                  return stickyTableHeadings;
                },
                setTableGridLines: function (on) {
                  tableGridLines = !!on;
                  ensureStyle();
                  return tableGridLines;
                },
                setPadTableCells: function (on) {
                  padTableCells = !!on;
                  ensureStyle();
                  return padTableCells;
                },
                setStickyTableFirstColumn: function (on) {
                  stickyTableFirstColumn = !!on;
                  ensureStyle();
                  return stickyTableFirstColumn;
                },
                setTopAlignTableCells: function (on) {
                  topAlignTableCells = !!on;
                  ensureStyle();
                  return topAlignTableCells;
                },
                setBoldTableFirstColumn: function (on) {
                  boldTableFirstColumn = !!on;
                  ensureStyle();
                  return boldTableFirstColumn;
                },
                setBiggerTableText: function (on) {
                  biggerTableText = !!on;
                  ensureStyle();
                  return biggerTableText;
                },
                setOneLineTableCells: function (on) {
                  oneLineTableCells = !!on;
                  ensureStyle();
                  return oneLineTableCells;
                },
                setTabularTableNumbers: function (on) {
                  tabularTableNumbers = !!on;
                  ensureStyle();
                  return tabularTableNumbers;
                },
                setLeftAlignTableCells: function (on) {
                  leftAlignTableCells = !!on;
                  ensureStyle();
                  return leftAlignTableCells;
                },
                setRoomierTableRows: function (on) {
                  roomierTableRows = !!on;
                  ensureStyle();
                  return roomierTableRows;
                },
                setSpaceListItems: function (on) {
                  spaceListItems = !!on;
                  ensureStyle();
                  return spaceListItems;
                },
                setIndentNestedLists: function (on) {
                  indentNestedLists = !!on;
                  ensureStyle();
                  return indentNestedLists;
                },
                setStripeListItems: function (on) {
                  stripeListItems = !!on;
                  ensureStyle();
                  return stripeListItems;
                },
                setBiggerListMarkers: function (on) {
                  biggerListMarkers = !!on;
                  ensureStyle();
                  return biggerListMarkers;
                },
                setRuleBetweenListItems: function (on) {
                  ruleBetweenListItems = !!on;
                  ensureStyle();
                  return ruleBetweenListItems;
                },
                setBarBesideQuotes: function (on) {
                  barBesideQuotes = !!on;
                  ensureStyle();
                  return barBesideQuotes;
                },
                setShadeQuotes: function (on) {
                  shadeQuotes = !!on;
                  ensureStyle();
                  return shadeQuotes;
                },
                setItalicQuotes: function (on) {
                  italicQuotes = !!on;
                  ensureStyle();
                  return italicQuotes;
                },
                setBiggerQuotes: function (on) {
                  biggerQuotes = !!on;
                  ensureStyle();
                  return biggerQuotes;
                },
                setSpaceAroundQuotes: function (on) {
                  spaceAroundQuotes = !!on;
                  ensureStyle();
                  return spaceAroundQuotes;
                },
                setBoldQuotes: function (on) {
                  boldQuotes = !!on;
                  ensureStyle();
                  return boldQuotes;
                },
                setIndentQuotes: function (on) {
                  indentQuotes = !!on;
                  ensureStyle();
                  return indentQuotes;
                },
                setPadInsideQuotes: function (on) {
                  padInsideQuotes = !!on;
                  ensureStyle();
                  return padInsideQuotes;
                },
                setOutlineQuotes: function (on) {
                  outlineQuotes = !!on;
                  ensureStyle();
                  return outlineQuotes;
                },
                setLineUnderQuotes: function (on) {
                  lineUnderQuotes = !!on;
                  ensureStyle();
                  return lineUnderQuotes;
                },
                setLineAboveQuotes: function (on) {
                  lineAboveQuotes = !!on;
                  ensureStyle();
                  return lineAboveQuotes;
                },
                setRoundCornersQuotes: function (on) {
                  roundCornersQuotes = !!on;
                  ensureStyle();
                  return roundCornersQuotes;
                },
                setShadowUnderQuotes: function (on) {
                  shadowUnderQuotes = !!on;
                  ensureStyle();
                  return shadowUnderQuotes;
                },
                setShadeCodeBlocks: function (on) {
                  shadeCodeBlocks = !!on;
                  ensureStyle();
                  return shadeCodeBlocks;
                },
                setOutlineCodeBlocks: function (on) {
                  outlineCodeBlocks = !!on;
                  ensureStyle();
                  return outlineCodeBlocks;
                },
                setShadowCodeBlocks: function (on) {
                  shadowCodeBlocks = !!on;
                  ensureStyle();
                  return shadowCodeBlocks;
                },
                setSpaceAroundCodeBlocks: function (on) {
                  spaceAroundCodeBlocks = !!on;
                  ensureStyle();
                  return spaceAroundCodeBlocks;
                },
                setPadInsideCodeBlocks: function (on) {
                  padInsideCodeBlocks = !!on;
                  ensureStyle();
                  return padInsideCodeBlocks;
                },
                setRoundCornersCodeBlocks: function (on) {
                  roundCornersCodeBlocks = !!on;
                  ensureStyle();
                  return roundCornersCodeBlocks;
                },
                setIndentCodeBlocks: function (on) {
                  indentCodeBlocks = !!on;
                  ensureStyle();
                  return indentCodeBlocks;
                },
                setBarBesideCodeBlocks: function (on) {
                  barBesideCodeBlocks = !!on;
                  ensureStyle();
                  return barBesideCodeBlocks;
                },
                setLineUnderCodeBlocks: function (on) {
                  lineUnderCodeBlocks = !!on;
                  ensureStyle();
                  return lineUnderCodeBlocks;
                },
                setLineAboveCodeBlocks: function (on) {
                  lineAboveCodeBlocks = !!on;
                  ensureStyle();
                  return lineAboveCodeBlocks;
                },
                setRightLineCodeBlocks: function (on) {
                  rightLineCodeBlocks = !!on;
                  ensureStyle();
                  return rightLineCodeBlocks;
                },
                setSpaceAboveHeadings: function (on) {
                  spaceAboveHeadings = !!on;
                  ensureStyle();
                  return spaceAboveHeadings;
                },
                setSpaceBelowHeadings: function (on) {
                  spaceBelowHeadings = !!on;
                  ensureStyle();
                  return spaceBelowHeadings;
                },
                setLineUnderHeadings: function (on) {
                  lineUnderHeadings = !!on;
                  ensureStyle();
                  return lineUnderHeadings;
                },
                setLineAboveHeadings: function (on) {
                  lineAboveHeadings = !!on;
                  ensureStyle();
                  return lineAboveHeadings;
                },
                setBarBesideHeadings: function (on) {
                  barBesideHeadings = !!on;
                  ensureStyle();
                  return barBesideHeadings;
                },
                setRightLineHeadings: function (on) {
                  rightLineHeadings = !!on;
                  ensureStyle();
                  return rightLineHeadings;
                },
                setOutlineHeadings: function (on) {
                  outlineHeadings = !!on;
                  ensureStyle();
                  return outlineHeadings;
                },
                setShadeHeadings: function (on) {
                  shadeHeadings = !!on;
                  ensureStyle();
                  return shadeHeadings;
                },
                setShadowHeadings: function (on) {
                  shadowHeadings = !!on;
                  ensureStyle();
                  return shadowHeadings;
                },
                setCenterHeadings: function (on) {
                  centerHeadings = !!on;
                  ensureStyle();
                  return centerHeadings;
                },
                setUnderlineHeadings: function (on) {
                  underlineHeadings = !!on;
                  ensureStyle();
                  return underlineHeadings;
                },
                setUppercaseHeadings: function (on) {
                  uppercaseHeadings = !!on;
                  ensureStyle();
                  return uppercaseHeadings;
                },
                setSpaceHeadingLetters: function (on) {
                  spaceHeadingLetters = !!on;
                  ensureStyle();
                  return spaceHeadingLetters;
                },
                setItalicHeadings: function (on) {
                  italicHeadings = !!on;
                  ensureStyle();
                  return italicHeadings;
                },
                setBoldHeadings: function (on) {
                  boldHeadings = !!on;
                  ensureStyle();
                  return boldHeadings;
                },
                setPadInsideHeadings: function (on) {
                  padInsideHeadings = !!on;
                  ensureStyle();
                  return padInsideHeadings;
                },
                setRoundCornersHeadings: function (on) {
                  roundCornersHeadings = !!on;
                  ensureStyle();
                  return roundCornersHeadings;
                },
                setIndentHeadings: function (on) {
                  indentHeadings = !!on;
                  ensureStyle();
                  return indentHeadings;
                },
                setSpaceHeadingWords: function (on) {
                  spaceHeadingWords = !!on;
                  ensureStyle();
                  return spaceHeadingWords;
                },
                setHighlightStyle: function (big, color) {
                  highlightBig = !!big;
                  // Whitelist only: the color comes from a fixed
                  // in-app list, never from the page or a pref
                  // string, so nothing else can reach the style.
                  if (['#F09609', '#FF2E88', '#00C853', '#B388FF']
                      .indexOf(color) >= 0) {
                    highlightColor = color;
                  }
                  ensureStyle();
                  return highlightColor;
                },
                primeFocus: function () {
                  // Popup may have autofocused a field (blue ring) before
                  // priming; orange starts as the only indicator.
                  clearRealFocus();
                  if (liveCursor()) { mark(cursor, true); return true; }
                  var list = focusables();
                  if (!list.length) return false;
                  for (var i = 0; i < list.length; i++) {
                    if (isEditable(list[i])) { mark(list[i]); return true; }
                  }
                  mark(list[0]);
                  return true;
                },
                stepFocus: stepFocus,
                activate: function () {
                  var cur = liveCursor();
                  var menu = openMenu();
                  if (menu && (!cur || !menu.contains(cur))) {
                    // Center with a menu/modal up and the cursor still
                    // on its trigger (or nowhere) steps into the menu;
                    // it must not re-click the trigger or jump to the
                    // composer behind the modal.
                    var inside = focusables(menu);
                    if (!inside.length) return 'none';
                    clearRealFocus();
                    mark(inside[0]);
                    return 'menu';
                  }
                  if (!cur) {
                    return this.focusComposer() ? 'editable' : 'none';
                  }
                  if (isEditable(cur)) {
                    handOff(cur);
                    return 'editable';
                  }
                  if ((cur.getAttribute &&
                      cur.getAttribute('data-message-author-role')) ||
                      (cur.tagName || '').toLowerCase() === 'pre' ||
                      (cur.tagName || '').toLowerCase() === 'table' ||
                      (cur.tagName || '').toLowerCase() === 'ul' ||
                      (cur.tagName || '').toLowerCase() === 'ol' ||
                      (cur.tagName || '').toLowerCase() === 'blockquote') {
                    // Center on a whole message (highlighted by a
                    // Next/Previous message jump) steps into it —
                    // its first button/link — never a click on the
                    // message body itself.
                    var insideMsg = focusables(cur);
                    if (!insideMsg.length) return 'none';
                    clearRealFocus();
                    mark(insideMsg[0]);
                    return 'message';
                  }
                  if ((cur.tagName || '').toLowerCase() === 'img') {
                    var src = imageSrc(cur);
                    return src ? 'image:' + src : 'none';
                  }
                  // No cur.focus() here: focusing before the click is
                  // what parked the blue ring on the button beside the
                  // orange cursor. Click only, then settle ownership.
                  clickTarget(cur);
                  return 'clicked';
                },
                focusComposer: function () {
                  var el = composer();
                  if (!el) return false;
                  var modal = openModal();
                  // Behind a modal the composer is not a typing target;
                  // the caller falls back to the modal's first field.
                  if (modal && !modal.contains(el)) return false;
                  handOff(el);
                  return true;
                },
                newChat: function () {
                  var els = document.querySelectorAll('a[href],button');
                  for (var i = 0; i < els.length; i++) {
                    var label = (els[i].getAttribute('aria-label') || '') + ' ' +
                      (els[i].textContent || '');
                    if (/new chat/i.test(label) && visible(els[i])) {
                      clickTarget(els[i]);
                      return true;
                    }
                  }
                  if ((location.hostname || '').indexOf('chatgpt.com') >= 0) {
                    location.assign('/');
                    return true;
                  }
                  return false;
                },
                toggleTemporaryChat: function () {
                  // Never click behind an open page menu/modal.
                  if (openMenu()) return 'menu';
                  // Switching temporary mode starts a fresh chat, so
                  // a typed draft (being edited or paused) would be
                  // thrown away; refuse and let the user send or
                  // clear it first, the same protection Back gives.
                  var comp = composer();
                  if (comp && draftTextLength(comp) > 0) return 'draft';
                  if (isEditable(document.activeElement)) return 'draft';
                  var els = document.querySelectorAll(
                    'button,[role="button"],[role="switch"],' +
                    '[role="menuitemcheckbox"],a[href]');
                  var target = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') +
                      ' ' + (el.getAttribute('title') || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    // A stop control on screen means a reply is still
                    // generating; switching chats then would fight
                    // the stream, so refuse and let the user stop it.
                    if (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      return 'generating';
                    }
                    // A mention inside a message, a composer tool, or
                    // a saved chat whose title says temporary is
                    // content, not the toggle.
                    if (el.closest && el.closest(
                        '[data-message-author-role],form')) continue;
                    var href = (el.getAttribute('href') || '');
                    if (href.indexOf('/c/') >= 0) continue;
                    var text = (el.textContent || '').toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    if (!target &&
                        (/temporary[-_ ]?chat/.test(testid) ||
                         /temporary[^.]{0,24}(chat|mode)/.test(label) ||
                         /(turn|switch|toggle|enable|disable|start|exit|leave|close)[^.]{0,24}temporary/.test(label) ||
                         text === 'temporary chat')) {
                      target = el;
                    }
                  }
                  if (!target) return 'none';
                  // Which way it was set, when the control says so:
                  // pressed/checked state, an on/off data-state, or a
                  // label that names the direction it will take. A
                  // bare icon with none of those answers 'toggled'
                  // rather than claiming a private chat started.
                  var state = null;
                  var pressed = target.getAttribute('aria-pressed');
                  var checked = target.getAttribute('aria-checked');
                  var dataState = (target.getAttribute('data-state') || '')
                    .toLowerCase();
                  var tlabel = ((target.getAttribute('aria-label') || '') +
                    ' ' + (target.getAttribute('title') || ''))
                    .toLowerCase();
                  if (pressed === 'true' || checked === 'true' ||
                      dataState === 'checked' || dataState === 'on' ||
                      /(turn|switch|toggle) off|disable|exit|leave|close/.test(tlabel) &&
                        /temporary/.test(tlabel)) {
                    state = 'on';
                  } else if (pressed === 'false' || checked === 'false' ||
                      dataState === 'unchecked' || dataState === 'off' ||
                      /(turn|switch|toggle) on|enable|start/.test(tlabel) &&
                        /temporary/.test(tlabel)) {
                    state = 'off';
                  } else if (/[?&]temporary-chat=true/.test(
                      location.search || '')) {
                    state = 'on';
                  }
                  clickTarget(target);
                  if (state === 'on') return 'off';
                  if (state === 'off') return 'on';
                  return 'toggled';
                },
                toggleChatList: function () {
                  var els = document.querySelectorAll(
                    'button,[role="button"],a[href]');
                  var open = null, close = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    var label = ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '') + ' ' +
                      (el.getAttribute('data-testid') || '')).toLowerCase();
                    if (!close &&
                        /(close|hide)[^.]{0,24}(sidebar|chat list|history|conversations)/.test(label)) {
                      close = el;
                    } else if (!open &&
                        (/(open|show)[^.]{0,24}(sidebar|chat list|history|conversations)/.test(label) ||
                         /^\s*(chat history|conversations|chat list)\s*$/.test(
                           (el.getAttribute('aria-label') || '').toLowerCase()))) {
                      open = el;
                    }
                  }
                  // A closed drawer's close button is off-canvas and
                  // visible() already excluded it, so a surviving close
                  // toggle means the drawer is open — prefer it even if
                  // an open toggle also stayed on screen.
                  var target = close || open;
                  if (!target) return 'none';
                  clickTarget(target);
                  if (close) return 'closed';
                  // Land the orange cursor on the first chat once the
                  // drawer slides in, unless the user already moved on
                  // or started typing in the meantime.
                  setTimeout(function () {
                    if (realFocus() && isEditable(realFocus())) return;
                    if (cursor && cursor !== target) return;
                    var links = document.querySelectorAll(
                      'a[href*="/c/"], nav a[href]');
                    for (var j = 0; j < links.length; j++) {
                      var a = links[j];
                      if (!visible(a)) continue;
                      if (/new chat/i.test(a.getAttribute('aria-label') || '')) continue;
                      clearRealFocus();
                      mark(a);
                      return;
                    }
                  }, 350);
                  return 'opened';
                },
                searchChats: function () {
                  // A draft being typed must never be yanked away to
                  // go searching; pausing typing first is deliberate.
                  if (isEditable(document.activeElement)) return 'editing';
                  var menu = openMenu();
                  if (menu) {
                    // Search dialog already up: refocus its box.
                    // Any other menu/modal owns the screen; never
                    // click behind it.
                    var inside = searchField(menu);
                    if (!inside) return 'menu';
                    handOff(inside);
                    return 'opened';
                  }
                  // Some layouts show the search box directly in the
                  // sidebar; typing focus goes straight there.
                  var field = searchField(null);
                  if (field) {
                    handOff(field);
                    return 'opened';
                  }
                  var els = document.querySelectorAll(
                    'button,[role="button"],a[href]');
                  var strong = null, weak = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    // A search mention inside a message is content,
                    // not the control.
                    if (el.closest && el.closest(
                        '[data-message-author-role],aside,nav')) continue;
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') +
                      ' ' + (el.getAttribute('title') || ''))
                      .toLowerCase().replace(/\s+/g, ' ').trim();
                    var text = (el.textContent || '').toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    // "Search the web" is a composer tool toggle,
                    // never the chat search.
                    if (/search[^.]{0,24}\bweb\b/.test(label + ' ' + text)) {
                      continue;
                    }
                    if (!strong &&
                        (/search[-_ ]?(chats|conversations|history)/.test(testid) ||
                         /search[^.]{0,24}(chats|conversations|history)/.test(label) ||
                         /(chats|conversations|history)[^.]{0,24}search/.test(label))) {
                      strong = el;
                    } else if (!weak &&
                        (label === 'search' || text === 'search')) {
                      weak = el;
                    }
                  }
                  var target = strong || weak;
                  if (!target) return 'none';
                  clickTarget(target);
                  // Land typing focus in the search box once the
                  // dialog opens, unless the user already moved on
                  // or started typing in the meantime. If the page
                  // opened something without a search box, mark its
                  // first stop so stepping still starts inside it.
                  setTimeout(function () {
                    if (realFocus() && isEditable(realFocus())) return;
                    if (cursor && cursor !== target) return;
                    var opened = openMenu();
                    var box = searchField(opened) || searchField(null);
                    if (box) {
                      handOff(box);
                      return;
                    }
                    if (opened) {
                      var stops = focusables(opened);
                      if (stops.length) {
                        clearRealFocus();
                        mark(stops[0]);
                      }
                    }
                  }, 350);
                  return 'opened';
                },
                chooseModel: function () {
                  // Never click behind an open page menu/modal: the
                  // model list is itself a menu, so one already up
                  // means step inside it or close it first.
                  if (openMenu()) return 'menu';
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  var strong = null, weak = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') +
                      ' ' + (el.getAttribute('title') || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    // A stop control on screen means a reply is still
                    // generating; switching model then would fight
                    // the stream, so refuse and let the user stop it.
                    if (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      return 'generating';
                    }
                    // The switcher lives in the page header, never in
                    // a message or the chat-history drawer; a model
                    // name mentioned there is not the control.
                    if (el.closest && el.closest(
                        'nav,aside,[data-message-author-role]')) continue;
                    var popup = (el.getAttribute('aria-haspopup') || '')
                      .toLowerCase();
                    var opensList = popup === 'menu' ||
                      popup === 'listbox' || popup === 'true';
                    if (!strong &&
                        /model[-_ ]?(switcher|selector|picker)/.test(testid)) {
                      strong = el;
                    } else if (!weak && opensList &&
                        (/(choose|select|switch|change)[^.]{0,24}model/.test(label) ||
                         /^model\b/.test(label) ||
                         /^(chatgpt|gpt[-\s]?\d|o\d)/.test(
                           (el.textContent || '').toLowerCase()
                             .replace(/\s+/g, ' ').trim()))) {
                      weak = el;
                    }
                  }
                  var target = strong || weak;
                  if (!target) return 'none';
                  clickTarget(target);
                  // Land the orange cursor on the first model once
                  // the list opens, unless the user already moved on
                  // or started typing in the meantime.
                  setTimeout(function () {
                    if (realFocus() && isEditable(realFocus())) return;
                    if (cursor && cursor !== target) return;
                    var menu = openMenu();
                    if (!menu) return;
                    var inside = focusables(menu);
                    if (!inside.length) return;
                    clearRealFocus();
                    mark(inside[0]);
                  }, 350);
                  return 'opened';
                },
                chatOptions: function () {
                  // Never click behind an open page menu/modal, and
                  // never yank a draft being typed into a rename box.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  // The control is hover-only (opacity 0 until the
                  // header or the drawer row is touched), so visible()
                  // would reject exactly what this exists to reach.
                  // Still refuse display:none / visibility:hidden,
                  // zero-size, off-canvas (a closed drawer) and
                  // disabled controls.
                  function usable(el) {
                    if (el.disabled) return false;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') {
                      return false;
                    }
                    var r = el.getBoundingClientRect();
                    if (r.width < 4 || r.height < 4) return false;
                    if (r.right <= 0 || r.left >= window.innerWidth) {
                      return false;
                    }
                    var st = window.getComputedStyle(el);
                    return st.display !== 'none' &&
                      st.visibility !== 'hidden';
                  }
                  function labelOf(el) {
                    return ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                  }
                  function testidOf(el) {
                    return (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                  }
                  function isOptions(el) {
                    var label = labelOf(el);
                    return /(conversation|chat)[-_ ]?(options|menu)/.test(
                        testidOf(el)) ||
                      /^(open )?(conversation|chat) options\b/.test(label) ||
                      /^options for (this )?(conversation|chat)\b/.test(label);
                  }
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  var header = null, weak = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    var label = labelOf(el);
                    // A stop control on screen means a reply is still
                    // generating; renaming or deleting then would
                    // fight the stream, so refuse and let the user
                    // stop it first.
                    if (testidOf(el) === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      if (visible(el)) return 'generating';
                      continue;
                    }
                    if (!usable(el)) continue;
                    // A message's own ... menu and the composer's
                    // tool buttons are not this chat's options.
                    if (el.closest && el.closest(
                        '[data-message-author-role],form')) continue;
                    // Every chat in the drawer carries an options
                    // button with the same label; one of those must
                    // never be guessed as this chat's (deleting the
                    // wrong chat is the failure that matters). Only
                    // a header control counts here; the drawer's is
                    // identified by its row below.
                    if (el.closest && el.closest('nav,aside')) continue;
                    if (!header && isOptions(el)) {
                      header = el;
                    } else if (!weak &&
                        /^(more options|more|options)[.!]?$/.test(label)) {
                      var popup = (el.getAttribute('aria-haspopup') || '')
                        .toLowerCase();
                      if (popup === 'menu' || popup === 'true') weak = el;
                    }
                  }
                  var target = header;
                  if (!target) {
                    // Drawer path: the current chat's own row. The
                    // row is named by its link (href matching this
                    // page, or aria-current), and the search widens
                    // only while the container still holds that one
                    // chat, so a neighbour's button can never match.
                    var links = document.querySelectorAll('a[href]');
                    var byHref = null, byCurrent = null;
                    for (var j = 0; j < links.length; j++) {
                      var a = links[j];
                      var href = (a.getAttribute('href') || '')
                        .split('#')[0].split('?')[0];
                      var path = href.replace(/^https?:\/\/[^\/]+/, '');
                      if (!byHref && path && location.pathname &&
                          path === location.pathname) {
                        byHref = a;
                      }
                      var cur = (a.getAttribute('aria-current') || '')
                        .toLowerCase();
                      if (!byCurrent && (cur === 'true' || cur === 'page')) {
                        byCurrent = a;
                      }
                    }
                    var current = byHref || byCurrent;
                    var box = current && current.parentElement;
                    for (var depth = 0; box && depth < 6 && !target;
                         depth++) {
                      var chatLinks = box.querySelectorAll ?
                        box.querySelectorAll('a[href*="/c/"]') : [];
                      if (chatLinks.length > 1) break;
                      var buttons = box.querySelectorAll ?
                        box.querySelectorAll('button,[role="button"]') : [];
                      for (var k = 0; k < buttons.length; k++) {
                        var b = buttons[k];
                        if (!usable(b)) continue;
                        if (b.closest && b.closest(
                            '[data-message-author-role],form')) continue;
                        if (isOptions(b) ||
                            /^(more options|more|options)[.!]?$/.test(
                              labelOf(b))) {
                          target = b;
                          break;
                        }
                      }
                      box = box.parentElement;
                    }
                  }
                  if (!target) target = weak;
                  if (!target) return 'none';
                  var prev = liveCursor();
                  clickTarget(target);
                  // Land the orange cursor on the first option once
                  // the menu opens, unless the user already moved on
                  // or started typing in the meantime. If no menu
                  // opened and the button is hover-invisible, put the
                  // cursor back where it was instead of leaving it
                  // on an element nobody can see.
                  setTimeout(function () {
                    if (realFocus() && isEditable(realFocus())) return;
                    if (cursor && cursor !== target) return;
                    var menu = openMenu();
                    if (menu) {
                      var inside = focusables(menu);
                      if (inside.length) {
                        clearRealFocus();
                        mark(inside[0]);
                        return;
                      }
                    }
                    if (!visible(target)) {
                      if (prev && prev !== target && prev.isConnected &&
                          visible(prev)) {
                        clearRealFocus();
                        mark(prev, true);
                      } else {
                        cursor = null;
                        unmark();
                      }
                    }
                  }, 350);
                  return 'opened';
                },
                highlightedChatOptions: function () {
                  // Same refusals as chatOptions: never behind an
                  // open page menu/modal, never yank a draft, never
                  // fight a generating reply.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  // Hover-only like the open chat's button, so
                  // opacity is not checked; display:none /
                  // visibility:hidden, zero-size, off-canvas and
                  // disabled still never count.
                  function usable(el) {
                    if (el.disabled) return false;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') {
                      return false;
                    }
                    var r = el.getBoundingClientRect();
                    if (r.width < 4 || r.height < 4) return false;
                    if (r.right <= 0 || r.left >= window.innerWidth) {
                      return false;
                    }
                    var st = window.getComputedStyle(el);
                    return st.display !== 'none' &&
                      st.visibility !== 'hidden';
                  }
                  function labelOf(el) {
                    return ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                  }
                  function testidOf(el) {
                    return (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                  }
                  function isOptions(el) {
                    var label = labelOf(el);
                    return /(conversation|chat)[-_ ]?(options|menu)/.test(
                        testidOf(el)) ||
                      /^(open )?(conversation|chat) options\b/.test(label) ||
                      /^options for (this )?(conversation|chat)\b/.test(label);
                  }
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (testidOf(el) === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(labelOf(el))) {
                      if (visible(el)) return 'generating';
                    }
                  }
                  // The highlight names the chat: the cursor on (or
                  // inside) its drawer/search link, or on something
                  // else in its drawer row — widening from there
                  // only while the container holds that one chat.
                  // A cursor out in the conversation never counts,
                  // however few chats the drawer holds.
                  var cur = liveCursor();
                  if (!cur) return 'nohighlight';
                  var link = null;
                  if (cur.closest) {
                    link = cur.closest('a[href*="/c/"]');
                  }
                  if (!link && cur.closest &&
                      cur.closest('nav,aside')) {
                    var row = cur.parentElement;
                    for (var depth = 0; row && depth < 6 && !link;
                         depth++) {
                      var rowLinks = row.querySelectorAll ?
                        row.querySelectorAll('a[href*="/c/"]') : [];
                      if (rowLinks.length > 1) break;
                      if (rowLinks.length === 1) link = rowLinks[0];
                      row = row.parentElement;
                    }
                  }
                  if (!link) return 'nohighlight';
                  // The options button lives in that chat's own
                  // row; widen only while the container still holds
                  // that one chat, so a neighbour's button (deleting
                  // the wrong chat) can never match.
                  var target = null;
                  var box = link.parentElement;
                  for (var d = 0; box && d < 6 && !target; d++) {
                    var chatLinks = box.querySelectorAll ?
                      box.querySelectorAll('a[href*="/c/"]') : [];
                    if (chatLinks.length > 1) break;
                    var buttons = box.querySelectorAll ?
                      box.querySelectorAll('button,[role="button"]') : [];
                    for (var k = 0; k < buttons.length; k++) {
                      var b = buttons[k];
                      if (!usable(b)) continue;
                      if (b.closest && b.closest(
                          '[data-message-author-role],form')) continue;
                      if (isOptions(b) ||
                          /^(more options|more|options)[.!]?$/.test(
                            labelOf(b))) {
                        target = b;
                        break;
                      }
                    }
                    box = box.parentElement;
                  }
                  if (!target) return 'none';
                  var prev = cur;
                  clickTarget(target);
                  // Land on the first option once the menu opens;
                  // if none opened and the button is hover-invisible,
                  // put the cursor back on the chat instead of
                  // stranding it where nobody can see it.
                  setTimeout(function () {
                    if (realFocus() && isEditable(realFocus())) return;
                    if (cursor && cursor !== target) return;
                    var menu = openMenu();
                    if (menu) {
                      var inside = focusables(menu);
                      if (inside.length) {
                        clearRealFocus();
                        mark(inside[0]);
                        return;
                      }
                    }
                    if (!visible(target)) {
                      if (prev && prev !== target && prev.isConnected &&
                          visible(prev)) {
                        clearRealFocus();
                        mark(prev, true);
                      } else {
                        cursor = null;
                        unmark();
                      }
                    }
                  }, 350);
                  return 'opened';
                },
                accountMenu: function () {
                  // Never click behind an open page menu/modal, and
                  // never yank a draft being typed into account
                  // screens.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) return 'editing';
                  function labelOf(el) {
                    return ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                  }
                  function testidOf(el) {
                    return (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                  }
                  function textOf(el) {
                    return (el.textContent || '').toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                  }
                  // The profile control sits at the bottom of the
                  // chat-history drawer: with the drawer closed it is
                  // off-canvas, which visible() rightly rejects for
                  // stepping but which is exactly the state this
                  // exists to get past. So classify off-canvas
                  // separately instead of discarding it; display:none
                  // / visibility:hidden / zero-size / disabled still
                  // never count. Opacity is not checked: a hover-only
                  // control is still the control.
                  function shape(el) {
                    if (el.disabled) return null;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') {
                      return null;
                    }
                    var r = el.getBoundingClientRect();
                    if (r.width < 4 || r.height < 4) return null;
                    var st = window.getComputedStyle(el);
                    if (st.display === 'none' ||
                        st.visibility === 'hidden') return null;
                    return { off: r.right <= 0 ||
                      r.left >= window.innerWidth };
                  }
                  function find() {
                    var els = document.querySelectorAll(
                      'button,[role="button"],a[href]');
                    var visProfile = null, visSettings = null,
                      visWeak = null, offProfile = null,
                      offSettings = null, offWeak = null;
                    for (var i = 0; i < els.length; i++) {
                      var el = els[i];
                      var label = labelOf(el);
                      // A stop control on screen means a reply is
                      // still generating; account screens then would
                      // fight the stream, so refuse and let the user
                      // stop it first.
                      if (testidOf(el) === 'stop-button' ||
                          /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                        if (visible(el)) return { generating: true };
                        continue;
                      }
                      var sh = shape(el);
                      if (!sh) continue;
                      // A profile mention inside a message, and the
                      // composer's tool buttons, are not the account
                      // control.
                      if (el.closest && el.closest(
                          '[data-message-author-role],form')) continue;
                      var inChrome = !!(el.closest && el.closest(
                        'nav,aside,header'));
                      var testid = testidOf(el);
                      var profile =
                        /(profile|account|user)[-_ ]?(menu|button|avatar)/.test(testid) ||
                        /(menu|button)[-_ ]?(profile|account)/.test(testid) ||
                        /^(open )?(your |my )?(profile|account|user)( menu)?[.!]?$/.test(label) ||
                        /(profile|account) menu/.test(label) ||
                        /menu for (your )?(profile|account)/.test(label);
                      // Some layouts put a plain Settings entry in
                      // the drawer/header itself; that is the same
                      // destination, but only in page chrome — a
                      // Settings button elsewhere is some other
                      // feature's.
                      var settings = inChrome &&
                        (label === 'settings' || textOf(el) === 'settings' ||
                         /(^|[-_])settings($|[-_])/.test(testid));
                      // Weak: a menu-opening chrome button carrying
                      // the account's email or an avatar image. A
                      // bare name is not guessed — clicking the wrong
                      // drawer button helps nobody.
                      var popup = (el.getAttribute('aria-haspopup') || '')
                        .toLowerCase();
                      var img = el.querySelector ?
                        el.querySelector('img') : null;
                      var imgAlt = img ?
                        (img.getAttribute('alt') || '').toLowerCase() : '';
                      var weak = inChrome &&
                        (popup === 'menu' || popup === 'true') &&
                        (textOf(el).indexOf('@') >= 0 ||
                         /(profile|account|avatar)/.test(imgAlt) ||
                         /\bavatar\b/.test(label));
                      if (profile) {
                        if (sh.off) { if (!offProfile) offProfile = el; }
                        else if (!visProfile) visProfile = el;
                      } else if (settings) {
                        if (sh.off) { if (!offSettings) offSettings = el; }
                        else if (!visSettings) visSettings = el;
                      } else if (weak) {
                        if (sh.off) { if (!offWeak) offWeak = el; }
                        else if (!visWeak) visWeak = el;
                      }
                    }
                    var target = visProfile || visSettings || visWeak ||
                      offProfile || offSettings || offWeak;
                    return { target: target,
                      off: !!(target && target === (offProfile ||
                        offSettings || offWeak) &&
                        target !== visProfile && target !== visSettings &&
                        target !== visWeak) };
                  }
                  function findSidebarToggle() {
                    var els = document.querySelectorAll(
                      'button,[role="button"],a[href]');
                    for (var i = 0; i < els.length; i++) {
                      var el = els[i];
                      if (el.disabled || !visible(el)) continue;
                      var label = labelOf(el) + ' ' + testidOf(el);
                      if (/(open|show)[^.]{0,24}(sidebar|chat list|history|conversations)/.test(label)) {
                        return el;
                      }
                    }
                    return null;
                  }
                  var prev = liveCursor();
                  // Land the orange cursor on the first entry once
                  // the account menu (or settings dialog) opens,
                  // unless the user already moved on or started
                  // typing. If nothing opened and the button is
                  // hover-invisible, put the cursor back where it
                  // was instead of stranding it unseen.
                  function press(target) {
                    clickTarget(target);
                    setTimeout(function () {
                      if (realFocus() && isEditable(realFocus())) return;
                      if (cursor && cursor !== target) return;
                      var menu = openMenu();
                      if (menu) {
                        var inside = focusables(menu);
                        if (inside.length) {
                          clearRealFocus();
                          mark(inside[0]);
                          return;
                        }
                      }
                      if (!visible(target)) {
                        if (prev && prev !== target && prev.isConnected &&
                            visible(prev)) {
                          clearRealFocus();
                          mark(prev, true);
                        } else {
                          cursor = null;
                          unmark();
                        }
                      }
                    }, 350);
                  }
                  var found = find();
                  if (found.generating) return 'generating';
                  if (!found.target) return 'none';
                  if (!found.off) {
                    press(found.target);
                    return 'opened';
                  }
                  // Profile is inside the closed drawer: open the
                  // drawer first, then press it once it is actually
                  // on screen. One retry covers a slow slide-in; if
                  // it still is not reachable the drawer is at
                  // least open and the cursor sits on its toggle,
                  // so stepping can take over from there.
                  var toggle = findSidebarToggle();
                  if (!toggle) return 'none';
                  clickTarget(toggle);
                  var attempts = 0;
                  function tryPress() {
                    if (realFocus() && isEditable(realFocus())) return;
                    if (cursor && cursor !== toggle) return;
                    var again = find();
                    if (again.target && !again.off) {
                      press(again.target);
                      return;
                    }
                    attempts++;
                    if (attempts < 2) setTimeout(tryPress, 450);
                  }
                  setTimeout(tryPress, 450);
                  return 'opened';
                },
                toggleVoice: function () {
                  var els = document.querySelectorAll('button,[role="button"]');
                  var stop = null, start = null, dictate = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    var label = ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '') + ' ' +
                      (el.getAttribute('data-testid') || '') + ' ' +
                      (el.textContent || '')).toLowerCase();
                    if (/(end|stop|close|exit|leave)[^.]{0,24}(voice|call|conversation)/.test(label) ||
                        /stop recording/.test(label)) {
                      if (!stop) stop = el;
                    } else if (/(start|begin|use|open)[^.]{0,24}voice|voice mode|voice chat/.test(label)) {
                      if (!start) start = el;
                    } else if (/dictat|microphone|start recording|(^| )mic( |$)/.test(label)) {
                      if (!dictate) dictate = el;
                    }
                  }
                  var target = stop || start || dictate;
                  if (!target) return 'none';
                  clickTarget(target);
                  return stop ? 'stopped' : 'started';
                },
                dictate: function () {
                  // Dictation only, never voice-conversation mode:
                  // the spoken words land in the message box to be
                  // read back and fixed before sending. A stop /
                  // finish dictation control (or the mic button
                  // itself while aria-pressed) stops listening.
                  // The composer's own mic wins over a stray
                  // microphone button elsewhere; a mic inside a
                  // sent message is never pressed, and nothing is
                  // clicked behind an open page menu.
                  var menu = openMenu();
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  var stop = null, start = null, startInForm = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    if (el.closest &&
                        el.closest('[data-message-author-role]')) continue;
                    var label = ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '') + ' ' +
                      (el.getAttribute('data-testid') || '') + ' ' +
                      (el.textContent || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    if (/(voice mode|voice chat|start voice|use voice)/.test(label)) {
                      continue;
                    }
                    var pressed = el.getAttribute &&
                      el.getAttribute('aria-pressed') === 'true';
                    if (/(stop|finish|end|cancel)[^.]{0,24}(dictat|recording|listening)/.test(label) ||
                        (pressed && /dictat|microphone|(^| )mic( |$)/.test(label))) {
                      if (!stop) stop = el;
                    } else if (/dictat|microphone|start recording|(^| )mic( |$)/.test(label)) {
                      if (el.closest && el.closest('form')) {
                        if (!startInForm) startInForm = el;
                      } else if (!start) {
                        start = el;
                      }
                    }
                  }
                  var target = stop || startInForm || start;
                  if (!target) return 'none';
                  if (menu && !(menu.contains && menu.contains(target))) {
                    return 'menu';
                  }
                  clickTarget(target);
                  return stop ? 'stopped' : 'started';
                },
                replyState: function () {
                  // The stop control on screen is the page's own
                  // "still generating" signal — the same one
                  // sendOrStop presses. Polled by the buzz watch;
                  // read-only, never clicks anything.
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') +
                      ' ' + (el.getAttribute('title') || ''))
                      .toLowerCase().replace(/\s+/g, ' ').trim();
                    if (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      return 'generating';
                    }
                  }
                  return 'idle';
                },
                sendOrStop: function () {
                  var els = document.querySelectorAll('button,[role="button"]');
                  var stop = null, send = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    var testid = (el.getAttribute('data-testid') || '').toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '')).toLowerCase().trim();
                    if (!stop && (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label))) {
                      stop = el;
                    } else if (!send && (testid === 'send-button' ||
                        /(^| )send (message|prompt)($| )/.test(label))) {
                      send = el;
                    }
                  }
                  var target = stop || send;
                  if (!target) return 'none';
                  clickTarget(target);
                  return stop ? 'stopped' : 'sent';
                },
                regenerateReply: function () {
                  var els = document.querySelectorAll(
                    'button,[role="button"],[role="menuitem"]');
                  var menu = openMenu();
                  var target = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '') + ' ' +
                      (el.textContent || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    // A stop control on screen means a reply is still
                    // generating; regenerating then would fight the
                    // stream, so refuse and let the user stop it first.
                    if (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      return 'generating';
                    }
                    if (/regenerate|retry/.test(testid) ||
                        /(^| )(regenerate|retry|try again|redo)( (response|reply|answer|generation))?[.!]?$/.test(label)) {
                      // Keep the last match: the newest reply carries
                      // the live retry control, older ones may be stale.
                      target = el;
                    }
                  }
                  if (!target) return 'none';
                  // Never click behind an open page menu/modal; a retry
                  // item inside that menu itself is fair game.
                  if (menu && !menu.contains(target)) return 'menu';
                  clickTarget(target);
                  return 'clicked';
                },
                continueReply: function () {
                  var els = document.querySelectorAll(
                    'button,[role="button"],[role="menuitem"]');
                  var menu = openMenu();
                  var target = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '') + ' ' +
                      (el.textContent || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    // A stop control on screen means the reply is still
                    // coming; continuing then would fight the stream.
                    if (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      return 'generating';
                    }
                    // The label must name continuing the reply: a bare
                    // Continue is just as likely a sign-in or setup
                    // step, and pressing that from here would be wrong.
                    if (/continue[-_ ]?(generating|response|reply|answer|generation)/.test(testid) ||
                        /^continue (generating|response|reply|answer|generation)[.!]?$/.test(label)) {
                      // Keep the last match: the newest cut-off reply
                      // carries the live control.
                      target = el;
                    }
                  }
                  if (!target) return 'none';
                  // Never click behind an open page menu/modal; a
                  // continue item inside that menu itself is fair game.
                  if (menu && !menu.contains(target)) return 'menu';
                  clickTarget(target);
                  return 'clicked';
                },
                switchReplyVersion: function (dir) {
                  if (openMenu()) return 'menu';
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (!turns.length) return 'none';
                  // Highlighted reply wins (jump/stepped inside it, or
                  // stepped onto one of its action buttons in the same
                  // turn container); otherwise the newest reply.
                  var target = null, targetIndex = turns.length - 1;
                  var node = liveCursor();
                  while (node && node !== document.body) {
                    if (node.getAttribute &&
                        node.getAttribute('data-message-author-role') ===
                          'assistant') { target = node; break; }
                    node = node.parentElement || node.parentNode;
                  }
                  if (!target) {
                    var cur = liveCursor();
                    var curBox = cur && cur.closest ? cur.closest(
                      'article,[data-testid^="conversation-turn"]') : null;
                    if (curBox && curBox.querySelector) {
                      target = curBox.querySelector(
                        '[data-message-author-role="assistant"]');
                    }
                  }
                  var highlighted = !!target;
                  if (target) {
                    for (var t = 0; t < turns.length; t++) {
                      if (turns[t] === target) targetIndex = t;
                    }
                  } else {
                    target = turns[targetIndex];
                  }
                  var targetBox = target.closest ? target.closest(
                    'article,[data-testid^="conversation-turn"]') : null;
                  // The version switcher is hover-only (opacity 0), so
                  // visible() would reject exactly the control this
                  // exists to reach. Still refuse display:none /
                  // visibility:hidden, zero-size and off-canvas. A
                  // disabled switcher is kept as a candidate so the
                  // first/last version can be reported, not hidden.
                  function shapeOk(el) {
                    var r = el.getBoundingClientRect();
                    if (r.width < 4 || r.height < 4) return false;
                    if (r.right <= 0 || r.left >= window.innerWidth) {
                      return false;
                    }
                    var st = window.getComputedStyle(el);
                    return st.display !== 'none' &&
                      st.visibility !== 'hidden';
                  }
                  function turnOf(el) {
                    var n = el;
                    while (n && n !== document.body) {
                      if (n.getAttribute &&
                          n.getAttribute('data-message-author-role')) {
                        return n;
                      }
                      n = n.parentElement || n.parentNode;
                    }
                    return null;
                  }
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  var unowned = [], inTarget = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') +
                      ' ' + (el.getAttribute('title') || '') + ' ' +
                      (el.textContent || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    // A stop control on screen means a reply is still
                    // generating; switching versions then would race
                    // the stream.
                    if (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      if (visible(el)) return 'generating';
                      continue;
                    }
                    var owner = turnOf(el);
                    var box = el.closest ? el.closest(
                      'article,[data-testid^="conversation-turn"]') : null;
                    var mine = owner === target ||
                      (box && targetBox && box === targetBox);
                    // The label must name a reply version, or be a bare
                    // Previous/Next inside the target reply's own turn
                    // (the switcher chevrons): a bare Previous anywhere
                    // else is some other pager (find, carousel, drawer).
                    var named = dir < 0
                      ? (/(prev|previous|older)[-_ ]?(response|reply|answer|version|generation)/.test(testid) ||
                         /^(previous|prev|older) (response|reply|answer|version|generation)[.!]?$/.test(label))
                      : (/(next|newer)[-_ ]?(response|reply|answer|version|generation)/.test(testid) ||
                         /^(next|newer) (response|reply|answer|version|generation)[.!]?$/.test(label));
                    var bare = mine && (dir < 0
                      ? /^(previous|prev)[.!]?$/.test(label)
                      : /^next[.!]?$/.test(label));
                    if ((!named && !bare) || !shapeOk(el)) continue;
                    if (owner && owner !== target) continue;
                    if (box && targetBox && box !== targetBox) continue;
                    if (mine) {
                      if (!inTarget) inTarget = el;
                    } else if (!owner) {
                      unowned.push(el);
                    }
                  }
                  var button = inTarget;
                  if (!button && unowned.length === turns.length) {
                    // One unowned switcher per reply, in page order:
                    // the target's is the same position.
                    button = unowned[targetIndex];
                  } else if (!button && unowned.length === 1 &&
                      targetIndex === turns.length - 1) {
                    button = unowned[0];
                  }
                  if (!button) return 'none';
                  if (button.disabled ||
                      (button.getAttribute &&
                       button.getAttribute('aria-disabled') === 'true')) {
                    return 'edge';
                  }
                  clickTarget(button);
                  // Leave the orange cursor on the reply itself, not
                  // its hover-only switcher button. The page may swap
                  // in a fresh message node for the other version, so
                  // re-find the same reply position if the old node
                  // left the page. A field the page opened keeps
                  // typing focus instead (one indicator).
                  var after = realFocus();
                  if (!(after && isEditable(after))) {
                    var landing = target;
                    if (!landing.isConnected) {
                      var now = document.querySelectorAll(
                        '[data-message-author-role="assistant"]');
                      landing = now[targetIndex] || null;
                    }
                    if (landing) mark(landing, true);
                  }
                  return (dir < 0 ? 'previous' : 'next') +
                    (highlighted ? '-highlighted' : '');
                },
                rateReply: function (good) {
                  if (openMenu()) return 'menu';
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (!turns.length) return 'none';
                  // Highlighted reply wins (jump/stepped inside it);
                  // otherwise the newest reply.
                  var target = null, targetIndex = turns.length - 1;
                  var node = liveCursor();
                  while (node && node !== document.body) {
                    if (node.getAttribute &&
                        node.getAttribute('data-message-author-role') ===
                          'assistant') { target = node; break; }
                    node = node.parentElement || node.parentNode;
                  }
                  if (!target) {
                    // Stepped onto one of a reply's action buttons:
                    // those can sit beside the message element inside
                    // the same turn container, not inside the message
                    // itself, so the container names the reply too.
                    var cur = liveCursor();
                    var curBox = cur && cur.closest ? cur.closest(
                      'article,[data-testid^="conversation-turn"]') : null;
                    if (curBox && curBox.querySelector) {
                      target = curBox.querySelector(
                        '[data-message-author-role="assistant"]');
                    }
                  }
                  var highlighted = !!target;
                  if (target) {
                    for (var t = 0; t < turns.length; t++) {
                      if (turns[t] === target) targetIndex = t;
                    }
                  } else {
                    target = turns[targetIndex];
                  }
                  // The thumbs controls are hover-only on the page
                  // (opacity 0 until the reply is touched), so
                  // visible() would reject exactly the controls this
                  // exists to reach. Still refuse display:none /
                  // visibility:hidden, zero-size, off-canvas and
                  // disabled controls, and never a like/dislike that
                  // belongs to something else: the label must name
                  // rating a reply, or the control must sit in the
                  // target reply's own turn container.
                  function usable(el) {
                    if (el.disabled) return false;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') {
                      return false;
                    }
                    var r = el.getBoundingClientRect();
                    if (r.width < 4 || r.height < 4) return false;
                    if (r.right <= 0 || r.left >= window.innerWidth) {
                      return false;
                    }
                    var st = window.getComputedStyle(el);
                    return st.display !== 'none' &&
                      st.visibility !== 'hidden';
                  }
                  function turnOf(el) {
                    var n = el;
                    while (n && n !== document.body) {
                      if (n.getAttribute &&
                          n.getAttribute('data-message-author-role')) {
                        return n;
                      }
                      n = n.parentElement || n.parentNode;
                    }
                    return null;
                  }
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  var unowned = [], inTarget = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') +
                      ' ' + (el.getAttribute('title') || '') + ' ' +
                      (el.textContent || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    // A stop control on screen means a reply is still
                    // generating; rating then would race the stream.
                    if (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      if (visible(el)) return 'generating';
                      continue;
                    }
                    var isRate = good
                      ? (/^(good|positive)[-_ ]?(response|reply|answer|feedback)?$/.test(testid) ||
                         /^thumbs?[-_ ]?up$/.test(testid) ||
                         /^(good (response|reply|answer)|thumbs up|like( this)?( response| reply| answer)?)[.!]?$/.test(label))
                      : (/^(bad|negative)[-_ ]?(response|reply|answer|feedback)?$/.test(testid) ||
                         /^thumbs?[-_ ]?down$/.test(testid) ||
                         /^(bad (response|reply|answer)|thumbs down|dislike( this)?( response| reply| answer)?)[.!]?$/.test(label));
                    if (!isRate || !usable(el)) continue;
                    var owner = turnOf(el);
                    if (owner && owner !== target) continue;
                    // Actions can sit beside the message element inside
                    // the same turn container rather than inside it.
                    var box = el.closest ? el.closest(
                      'article,[data-testid^="conversation-turn"]') : null;
                    var targetBox = target.closest ? target.closest(
                      'article,[data-testid^="conversation-turn"]') : null;
                    if (owner === target ||
                        (box && targetBox && box === targetBox)) {
                      if (!inTarget) inTarget = el;
                    } else if (!owner) {
                      unowned.push(el);
                    }
                  }
                  var button = inTarget;
                  if (!button && unowned.length === turns.length) {
                    // One unowned rating button per reply, in page
                    // order: the target's is the same position.
                    button = unowned[targetIndex];
                  } else if (!button && unowned.length === 1 &&
                      targetIndex === turns.length - 1) {
                    button = unowned[0];
                  }
                  if (!button) return 'none';
                  // Already rated this way: clicking again would
                  // toggle the rating off, which is not what choosing
                  // it from the menu means.
                  if (button.getAttribute &&
                      button.getAttribute('aria-pressed') === 'true') {
                    return 'already';
                  }
                  clickTarget(button);
                  // Leave the orange cursor on the rated reply, not
                  // on its hover-only button: that button is opacity
                  // 0, so the cursor would be invisible and the next
                  // menu action would lose which reply was picked.
                  // A feedback field the page opened keeps typing
                  // focus instead (one indicator).
                  var after = realFocus();
                  if (!(after && isEditable(after))) mark(target, true);
                  return (good ? 'good' : 'bad') +
                    (highlighted ? '-highlighted' : '');
                },
                editMessage: function () {
                  if (openMenu()) return 'menu';
                  var focus = realFocus();
                  if (focus && isEditable(focus)) return 'editing';
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="user"]');
                  if (!turns.length) return 'none';
                  // Highlighted own message wins (jump/stepped inside
                  // it); otherwise the newest message you sent.
                  var target = null, targetIndex = turns.length - 1;
                  var cur = liveCursor();
                  var node = cur;
                  while (node && node !== document.body) {
                    if (node.getAttribute &&
                        node.getAttribute('data-message-author-role') ===
                          'user') { target = node; break; }
                    node = node.parentElement || node.parentNode;
                  }
                  if (target) {
                    for (var t = 0; t < turns.length; t++) {
                      if (turns[t] === target) targetIndex = t;
                    }
                  } else {
                    target = turns[targetIndex];
                  }
                  // The edit button is hover-only on the page (opacity
                  // 0 until the message is touched), so visible() would
                  // reject exactly the control this exists to reach.
                  // Still refuse display:none / visibility:hidden,
                  // zero-size, off-canvas and disabled controls, and
                  // never an "Edit" that belongs to something else
                  // (profile, title, canvas): the label must be the
                  // message edit, or the control must sit in the
                  // target message's own turn container.
                  function usable(el) {
                    if (el.disabled) return false;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') {
                      return false;
                    }
                    var r = el.getBoundingClientRect();
                    if (r.width < 4 || r.height < 4) return false;
                    if (r.right <= 0 || r.left >= window.innerWidth) {
                      return false;
                    }
                    var st = window.getComputedStyle(el);
                    return st.display !== 'none' &&
                      st.visibility !== 'hidden';
                  }
                  function turnOf(el) {
                    var n = el;
                    while (n && n !== document.body) {
                      if (n.getAttribute &&
                          n.getAttribute('data-message-author-role')) {
                        return n;
                      }
                      n = n.parentElement || n.parentNode;
                    }
                    return null;
                  }
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  var edits = [], inTarget = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') +
                      ' ' + (el.getAttribute('title') || '') + ' ' +
                      (el.textContent || '')).toLowerCase()
                      .replace(/\s+/g, ' ').trim();
                    // A stop control on screen means a reply is still
                    // generating; editing then would fight the stream.
                    if (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      if (visible(el)) return 'generating';
                      continue;
                    }
                    var isEdit = /edit[-_ ]?(message|prompt)/.test(testid) ||
                      /^edit( message| prompt)?[.!]?$/.test(label);
                    if (!isEdit || !usable(el)) continue;
                    var owner = turnOf(el);
                    if (owner && owner !== target) continue;
                    // Actions can sit beside the message element inside
                    // the same turn container rather than inside it.
                    var box = el.closest ? el.closest(
                      'article,[data-testid^="conversation-turn"]') : null;
                    var targetBox = target.closest ? target.closest(
                      'article,[data-testid^="conversation-turn"]') : null;
                    if (owner === target ||
                        (box && targetBox && box === targetBox)) {
                      if (!inTarget) inTarget = el;
                    } else if (!owner) {
                      edits.push(el);
                    }
                  }
                  var button = inTarget;
                  if (!button && edits.length === turns.length) {
                    // One unowned edit button per sent message, in page
                    // order: the target's is the same position.
                    button = edits[targetIndex];
                  } else if (!button && edits.length === 1 &&
                      targetIndex === turns.length - 1) {
                    button = edits[0];
                  }
                  if (!button) return 'none';
                  clickTarget(button);
                  // The page swaps the message for a text field; land
                  // typing focus in it (one indicator: its own ring),
                  // unless the user already moved on or started typing
                  // somewhere else in the meantime.
                  setTimeout(function () {
                    var now = realFocus();
                    if (now && isEditable(now)) return;
                    if (cursor && cursor !== button &&
                        cursor !== target) return;
                    var fields = document.querySelectorAll(
                      'textarea,[contenteditable="true"]');
                    var box = target.closest ? target.closest(
                      'article,[data-testid^="conversation-turn"]') : null;
                    for (var j = 0; j < fields.length; j++) {
                      var f = fields[j];
                      if (!visible(f) || f === composer()) continue;
                      if (box && !box.contains(f)) continue;
                      handOff(f);
                      return;
                    }
                  }, 350);
                  return 'opened';
                },
                attachFile: function () {
                  var els = document.querySelectorAll('button,[role="button"]');
                  var strong = null, weak = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    var label = ((el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '') + ' ' +
                      (el.getAttribute('data-testid') || '')).toLowerCase();
                    // Never a remove/download/share control that merely
                    // mentions an attachment or a file.
                    if (/(remove|delete|download|share|preview)/.test(label)) continue;
                    if (!strong && /(attach|upload)[^.]{0,24}(file|photo|image|document|attachment)/.test(label)) {
                      strong = el;
                    } else if (!weak &&
                        (/add files/.test(label) ||
                         /add[^.]{0,24}(photo|image|attachment)/.test(label) ||
                         label.trim() === 'attach' || label.trim() === 'upload')) {
                      weak = el;
                    }
                  }
                  var target = strong || weak;
                  if (!target) return 'none';
                  clickTarget(target);
                  return 'opening';
                },
                removeAttachment: function () {
                  if (openMenu()) return 'menu';
                  var box = composer();
                  // A control labelled for removing an attachment
                  // may sit just outside the composer form, but a
                  // bare remove/x only counts inside it (where the
                  // attachment chips live), and a delete button in
                  // the chat list or under a message is never
                  // pressed from here.
                  var form = box && box.closest ? box.closest('form') : null;
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  var strong = null, weak = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') continue;
                    if (el.closest && el.closest(
                        '[data-message-author-role],aside,nav')) continue;
                    var label = ((el.getAttribute('aria-label') || '') +
                      ' ' + (el.getAttribute('title') || '') + ' ' +
                      (el.getAttribute('data-testid') || '')).toLowerCase();
                    var inForm = !!(form && form.contains(el));
                    if (!strong &&
                        /(remove|delete|clear)[^.]{0,24}(attachment|file|image|photo|upload)/.test(label)) {
                      strong = el;
                    } else if (!weak && inForm &&
                        (label.trim() === 'remove' ||
                         label.trim() === 'remove file' ||
                         label.trim() === 'x')) {
                      // A bare remove/x only counts inside the
                      // composer form, where the attachment chips
                      // live; the same label elsewhere is some
                      // other control entirely.
                      weak = el;
                    }
                  }
                  var target = strong || weak;
                  if (!target) return 'none';
                  clickTarget(target);
                  // The chip (and the clicked button) is gone: do
                  // not leave the orange cursor on a removed node.
                  if (!target.isConnected || !visible(target)) {
                    cursor = null;
                    unmark();
                    var typing = realFocus();
                    if (!typing || !isEditable(typing)) {
                      clearRealFocus();
                      if (box && box.isConnected && visible(box)) {
                        mark(box, true);
                      }
                    }
                  }
                  return 'removed';
                },
                chatTools: function () {
                  // Never click behind an open page menu/modal, and
                  // never yank typing focus out of a draft: pause
                  // typing first (the draft stays), then choose.
                  if (openMenu()) return 'menu';
                  if (isEditable(document.activeElement)) {
                    return 'editing';
                  }
                  var box = composer();
                  var form = box && box.closest ?
                    box.closest('form') : null;
                  var els = document.querySelectorAll(
                    'button,[role="button"]');
                  var strong = null, weak = null;
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (el.disabled || !visible(el)) continue;
                    if (el.getAttribute &&
                        el.getAttribute('aria-disabled') === 'true') {
                      continue;
                    }
                    var testid = (el.getAttribute('data-testid') || '')
                      .toLowerCase();
                    var label = ((el.getAttribute('aria-label') || '') +
                      ' ' + (el.getAttribute('title') || ''))
                      .toLowerCase().replace(/\s+/g, ' ').trim();
                    // A stop control on screen means a reply is
                    // still generating; switching tools then would
                    // fight the stream, so refuse and let the user
                    // stop it first.
                    if (testid === 'stop-button' ||
                        /(stop|cancel)[^.]{0,24}(generating|streaming|response|reply|answer)/.test(label)) {
                      return 'generating';
                    }
                    // The tools control lives by the message box,
                    // never in a message, the chat list or the
                    // header; a tools mention there is content.
                    if (el.closest && el.closest(
                        '[data-message-author-role],aside,nav,header')) {
                      continue;
                    }
                    // Neighbouring composer controls are not tools:
                    // attach, voice, dictate, send and model keep
                    // their own menu entries.
                    if (/(attach|upload|voice|dictate|microphone|send|model|search)/.test(label + ' ' + testid)) {
                      continue;
                    }
                    var popup = (el.getAttribute('aria-haspopup') || '')
                      .toLowerCase();
                    var opensList = popup === 'menu' ||
                      popup === 'listbox' || popup === 'true';
                    var inForm = !!(form && form.contains(el));
                    if (!strong && opensList &&
                        (/(^|[-_ ])tools?($|[-_ ])/.test(testid) ||
                         label === 'tools' || label === 'chat tools' ||
                         label === 'more tools' ||
                         /^(open|show|choose|select)[^.]{0,16}\btools\b/.test(label))) {
                      strong = el;
                    } else if (!weak && opensList && inForm &&
                        /\btools\b/.test(label)) {
                      weak = el;
                    }
                  }
                  var target = strong || weak;
                  if (!target) return 'none';
                  clickTarget(target);
                  // Land the orange cursor on the first tool once
                  // the list opens, unless the user already moved
                  // on or started typing in the meantime.
                  setTimeout(function () {
                    if (realFocus() && isEditable(realFocus())) return;
                    if (cursor && cursor !== target) return;
                    var menu = openMenu();
                    if (!menu) return;
                    var inside = focusables(menu);
                    if (!inside.length) return;
                    clearRealFocus();
                    mark(inside[0]);
                  }, 350);
                  return 'opened';
                },
                conversationText: function () {
                  var turns = document.querySelectorAll(
                    '[data-message-author-role]');
                  var parts = [], kept = [];
                  for (var i = 0; i < turns.length; i++) {
                    var el = turns[i];
                    var role = el.getAttribute('data-message-author-role');
                    // Only the two sides of the chat; system/tool turns
                    // are page machinery, not conversation to share.
                    if (role !== 'user' && role !== 'assistant') continue;
                    // A turn nested inside a kept turn would repeat it.
                    var nested = false;
                    for (var j = 0; j < kept.length; j++) {
                      if (kept[j] !== el && kept[j].contains &&
                          kept[j].contains(el)) { nested = true; break; }
                    }
                    if (nested) continue;
                    var text = (el.innerText || el.textContent || '')
                      .replace(/\n{3,}/g, '\n\n').trim();
                    if (!text) continue;
                    kept.push(el);
                    parts.push((role === 'user' ? 'You' : 'ChatGPT') +
                      ':\n' + text);
                  }
                  if (!parts.length) return null;
                  var out = parts.join('\n\n');
                  if (out.length > 100000) {
                    // Keep the newest end, and say so in the text
                    // itself so the recipient is not misled.
                    var note = '[Earlier messages omitted: ' +
                      'chat too long to share whole]\n\n';
                    out = note + out.slice(out.length -
                      (100000 - note.length));
                  }
                  return out;
                },
                messageText: function (newestOnly) {
                  // Copy / read aloud target: the highlighted message
                  // when the orange cursor is on it (Next/Previous
                  // jump) or inside it (stepped to one of its
                  // buttons), else the newest assistant reply. The
                  // one-line header tells the app which was picked.
                  // newestOnly (auto-read) skips the highlight: the
                  // reply that just landed is the one to speak.
                  function pick(el, kind) {
                    var text = (el.innerText || el.textContent || '')
                      .trim();
                    if (!text) return null;
                    if (text.length > 100000) {
                      text = text.slice(0, 100000);
                    }
                    return kind + '\n' + text;
                  }
                  var cur = newestOnly ? null : liveCursor();
                  var node = cur;
                  while (node && node !== document.body) {
                    var role = node.getAttribute &&
                      node.getAttribute('data-message-author-role');
                    if (role === 'user' || role === 'assistant') {
                      var own = pick(node, 'highlighted');
                      if (own) return own;
                      break;
                    }
                    node = node.parentElement || node.parentNode;
                  }
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (!turns.length) return null;
                  return pick(turns[turns.length - 1], 'last');
                },
                codeBlockText: function () {
                  function codeText(pre) {
                    if (!pre) return null;
                    // The code element only: a block header (language
                    // name, the page copy button) must not ride along.
                    var code = pre.querySelector ?
                      pre.querySelector('code') : null;
                    var text = ((code || pre).textContent || '')
                      .replace(/\n+$/, '');
                    if (!text.trim()) return null;
                    return text.length > 100000 ?
                      text.slice(0, 100000) : text;
                  }
                  // Highlighted message (Next/Previous message jump):
                  // its first block. Highlight inside a block: that one.
                  var cur = liveCursor();
                  if (cur) {
                    var node = cur;
                    while (node && node !== document.body) {
                      if ((node.tagName || '').toLowerCase() === 'pre') {
                        var own = codeText(node);
                        if (own) return own;
                      }
                      node = node.parentElement || node.parentNode;
                    }
                    if (cur.querySelectorAll) {
                      var inCur = cur.querySelectorAll('pre');
                      for (var i = 0; i < inCur.length; i++) {
                        var inText = codeText(inCur[i]);
                        if (inText) return inText;
                      }
                    }
                  }
                  // Else the block most on screen right now.
                  var pres = document.querySelectorAll('pre');
                  var best = null, bestScore = 0;
                  for (var j = 0; j < pres.length; j++) {
                    if (!visible(pres[j])) continue;
                    var r = pres[j].getBoundingClientRect();
                    var score = Math.min(r.bottom, window.innerHeight) -
                      Math.max(r.top, 0);
                    if (score > bestScore && codeText(pres[j])) {
                      bestScore = score; best = pres[j];
                    }
                  }
                  if (best) return codeText(best);
                  // Else the newest reply's last block, then any block.
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (turns.length) {
                    var inTurn = turns[turns.length - 1]
                      .querySelectorAll('pre');
                    for (var k = inTurn.length - 1; k >= 0; k--) {
                      var turnText = codeText(inTurn[k]);
                      if (turnText) return turnText;
                    }
                  }
                  for (var m = pres.length - 1; m >= 0; m--) {
                    var anyText = codeText(pres[m]);
                    if (anyText) return anyText;
                  }
                  return null;
                },
                tableText: function () {
                  function cellText(node) {
                    if (!node) return '';
                    if (node.nodeType === 3) return node.nodeValue || '';
                    if ((node.tagName || '').toLowerCase() === 'table') {
                      return '';
                    }
                    var out = '';
                    var kids = node.childNodes || [];
                    for (var i = 0; i < kids.length; i++) {
                      out += cellText(kids[i]);
                    }
                    // Stub/simple nodes without childNodes still
                    // answer through textContent.
                    return kids.length ? out : (node.textContent || '');
                  }
                  function tableText(table) {
                    if (!table || !table.querySelectorAll) return null;
                    var rows = table.querySelectorAll('tr');
                    var lines = [];
                    for (var i = 0; i < rows.length; i++) {
                      // A nested table's rows belong to that table,
                      // not this one; they would double every cell.
                      if (rows[i].closest &&
                          rows[i].closest('table') !== table) continue;
                      var cells = rows[i].querySelectorAll('th,td');
                      var vals = [];
                      for (var j = 0; j < cells.length; j++) {
                        if (cells[j].closest &&
                            cells[j].closest('tr') !== rows[i]) continue;
                        // One cell, one field: tabs and line breaks
                        // inside a cell would break the columns, and
                        // a nested table's text is not this cell's.
                        vals.push(cellText(cells[j])
                          .replace(/\s+/g, ' ').trim());
                      }
                      if (vals.join('').trim()) {
                        lines.push(vals.join('\t'));
                      }
                    }
                    if (!lines.length) return null;
                    var text = lines.join('\n');
                    return text.length > 100000 ?
                      text.slice(0, 100000) : text;
                  }
                  // Highlighted message: its first table. Highlight
                  // inside a table: that one.
                  var cur = liveCursor();
                  if (cur) {
                    var node = cur;
                    while (node && node !== document.body) {
                      if ((node.tagName || '').toLowerCase() === 'table') {
                        var own = tableText(node);
                        if (own) return own;
                      }
                      node = node.parentElement || node.parentNode;
                    }
                    if (cur.querySelectorAll) {
                      var inCur = cur.querySelectorAll('table');
                      for (var i = 0; i < inCur.length; i++) {
                        var inText = tableText(inCur[i]);
                        if (inText) return inText;
                      }
                    }
                  }
                  // Else the table most on screen right now.
                  var tables = document.querySelectorAll('table');
                  var best = null, bestScore = 0;
                  for (var j = 0; j < tables.length; j++) {
                    if (!visible(tables[j])) continue;
                    var r = tables[j].getBoundingClientRect();
                    var score = Math.min(r.bottom, window.innerHeight) -
                      Math.max(r.top, 0);
                    if (score > bestScore && tableText(tables[j])) {
                      bestScore = score; best = tables[j];
                    }
                  }
                  if (best) return tableText(best);
                  // Else the newest reply's last table, then any table.
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (turns.length) {
                    var inTurn = turns[turns.length - 1]
                      .querySelectorAll('table');
                    for (var k = inTurn.length - 1; k >= 0; k--) {
                      var turnText = tableText(inTurn[k]);
                      if (turnText) return turnText;
                    }
                  }
                  for (var m = tables.length - 1; m >= 0; m--) {
                    var anyText = tableText(tables[m]);
                    if (anyText) return anyText;
                  }
                  return null;
                },
                listText: function () {
                  function isList(node) {
                    var t = (node && node.tagName || '').toLowerCase();
                    return t === 'ul' || t === 'ol';
                  }
                  function ownText(node) {
                    // An item's own words only: a nested list is
                    // written as its own indented lines below, not
                    // run into the parent item's line.
                    if (!node) return '';
                    if (node.nodeType === 3) return node.nodeValue || '';
                    if (isList(node)) return '';
                    var out = '';
                    var kids = node.childNodes || [];
                    for (var i = 0; i < kids.length; i++) {
                      out += ownText(kids[i]);
                    }
                    return kids.length ? out : (node.textContent || '');
                  }
                  function lines(list, depth, out) {
                    var ordered =
                      (list.tagName || '').toLowerCase() === 'ol';
                    var num = 1;
                    if (ordered && list.getAttribute) {
                      var start = parseInt(
                        list.getAttribute('start'), 10);
                      if (!isNaN(start)) num = start;
                    }
                    var kids = list.childNodes || [];
                    for (var i = 0; i < kids.length; i++) {
                      var item = kids[i];
                      if ((item.tagName || '').toLowerCase() !== 'li') {
                        continue;
                      }
                      var text = ownText(item)
                        .replace(/\s+/g, ' ').trim();
                      var box = item.querySelector ?
                        item.querySelector(
                          'input[type="checkbox"]') : null;
                      if (box) {
                        text = (box.checked ? '[x] ' : '[ ] ') + text;
                      }
                      var indent = '';
                      for (var d = 0; d < depth; d++) indent += '  ';
                      if (text) {
                        out.push(indent +
                          (ordered ? (num + '. ') : '- ') + text);
                      }
                      if (ordered) num++;
                      var sub = item.childNodes || [];
                      for (var j = 0; j < sub.length; j++) {
                        if (isList(sub[j])) {
                          lines(sub[j], depth + 1, out);
                        } else if (sub[j].querySelectorAll) {
                          var deep = sub[j].querySelectorAll('ul,ol');
                          for (var q = 0; q < deep.length; q++) {
                            if (deep[q].closest &&
                                deep[q].closest('li') === item &&
                                (!deep[q].parentElement ||
                                 !isList(deep[q].parentElement))) {
                              lines(deep[q], depth + 1, out);
                            }
                          }
                        }
                      }
                    }
                  }
                  function listText(list) {
                    if (!list) return null;
                    var out = [];
                    lines(list, 0, out);
                    if (!out.length) return null;
                    var text = out.join('\n');
                    return text.length > 100000 ?
                      text.slice(0, 100000) : text;
                  }
                  function messageLists(root) {
                    var els = (root || document).querySelectorAll(
                      '[data-message-author-role] ul, ' +
                      '[data-message-author-role] ol');
                    var top = [];
                    for (var i = 0; i < els.length; i++) {
                      var nested = false;
                      for (var j = 0; j < top.length; j++) {
                        if (top[j].contains &&
                            top[j].contains(els[i])) {
                          nested = true; break;
                        }
                      }
                      if (!nested) top.push(els[i]);
                    }
                    return top;
                  }
                  // Highlighted list (or cursor inside one): the
                  // outermost list around it. Highlighted message:
                  // its first list.
                  var cur = liveCursor();
                  if (cur) {
                    var node = cur, outermost = null;
                    while (node && node !== document.body) {
                      if (isList(node)) outermost = node;
                      node = node.parentElement || node.parentNode;
                    }
                    if (outermost) {
                      var own = listText(outermost);
                      if (own) return own;
                    }
                    if (cur.querySelectorAll) {
                      var inCur = cur.querySelectorAll('ul,ol');
                      for (var i = 0; i < inCur.length; i++) {
                        var inText = listText(inCur[i]);
                        if (inText) return inText;
                      }
                    }
                  }
                  // Else the message list most on screen right now.
                  var lists = messageLists(document);
                  var best = null, bestScore = 0;
                  for (var j = 0; j < lists.length; j++) {
                    if (!visible(lists[j])) continue;
                    var r = lists[j].getBoundingClientRect();
                    var score = Math.min(r.bottom, window.innerHeight) -
                      Math.max(r.top, 0);
                    if (score > bestScore && listText(lists[j])) {
                      bestScore = score; best = lists[j];
                    }
                  }
                  if (best) return listText(best);
                  // Else the newest reply's last list, then the
                  // newest message list. Never a navigation list.
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (turns.length) {
                    var inTurn = messageLists(
                      turns[turns.length - 1]);
                    for (var k = inTurn.length - 1; k >= 0; k--) {
                      var turnText = listText(inTurn[k]);
                      if (turnText) return turnText;
                    }
                  }
                  for (var m = lists.length - 1; m >= 0; m--) {
                    var anyText = listText(lists[m]);
                    if (anyText) return anyText;
                  }
                  return null;
                },
                quoteText: function () {
                  function isQuote(node) {
                    return (node && node.tagName || '')
                      .toLowerCase() === 'blockquote';
                  }
                  function quoteText(quote) {
                    if (!quote) return null;
                    var raw = quote.innerText ||
                      quote.textContent || '';
                    var lines = raw.split('\n').map(function (ln) {
                      return ln.replace(/\s+/g, ' ').trim();
                    }).filter(function (ln) { return ln; });
                    if (!lines.length) return null;
                    var text = lines.map(function (ln) {
                      return '> ' + ln;
                    }).join('\n');
                    return text.length > 100000 ?
                      text.slice(0, 100000) : text;
                  }
                  function messageQuotes(root) {
                    var els = (root || document).querySelectorAll(
                      '[data-message-author-role] blockquote');
                    var top = [];
                    for (var i = 0; i < els.length; i++) {
                      var nested = false;
                      for (var j = 0; j < top.length; j++) {
                        if (top[j].contains &&
                            top[j].contains(els[i])) {
                          nested = true; break;
                        }
                      }
                      if (!nested) top.push(els[i]);
                    }
                    return top;
                  }
                  // Highlighted quote (or cursor inside one): the
                  // outermost quote around it. Highlighted message:
                  // its first quote.
                  var cur = liveCursor();
                  if (cur) {
                    var node = cur, outermost = null;
                    while (node && node !== document.body) {
                      if (isQuote(node)) outermost = node;
                      node = node.parentElement || node.parentNode;
                    }
                    if (outermost) {
                      var own = quoteText(outermost);
                      if (own) return own;
                    }
                    if (cur.querySelectorAll) {
                      var inCur = cur.querySelectorAll('blockquote');
                      for (var i = 0; i < inCur.length; i++) {
                        var inText = quoteText(inCur[i]);
                        if (inText) return inText;
                      }
                    }
                  }
                  // Else the message quote most on screen right now.
                  var quotes = messageQuotes(document);
                  var best = null, bestScore = 0;
                  for (var j = 0; j < quotes.length; j++) {
                    if (!visible(quotes[j])) continue;
                    var r = quotes[j].getBoundingClientRect();
                    var score = Math.min(r.bottom, window.innerHeight) -
                      Math.max(r.top, 0);
                    if (score > bestScore && quoteText(quotes[j])) {
                      bestScore = score; best = quotes[j];
                    }
                  }
                  if (best) return quoteText(best);
                  // Else the newest reply's last quote, then the
                  // newest message quote.
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (turns.length) {
                    var inTurn = messageQuotes(
                      turns[turns.length - 1]);
                    for (var t = inTurn.length - 1; t >= 0; t--) {
                      var turnText = quoteText(inTurn[t]);
                      if (turnText) return turnText;
                    }
                  }
                  for (var m = quotes.length - 1; m >= 0; m--) {
                    var anyText = quoteText(quotes[m]);
                    if (anyText) return anyText;
                  }
                  return null;
                },
                paragraphText: function () {
                  // One paragraph of prose: the highlighted one,
                  // else a highlighted message's first, else the
                  // one most on screen, else the newest reply's
                  // last. Paragraphs inside a list, quote, table
                  // or code block belong to those copies instead.
                  function nestedIn(para) {
                    var host = para.parentElement;
                    while (host) {
                      var tag = (host.tagName || '').toLowerCase();
                      if (tag === 'li' || tag === 'blockquote' ||
                          tag === 'table' || tag === 'pre') return true;
                      if (host.getAttribute &&
                          host.getAttribute('data-message-author-role')) {
                        return false;
                      }
                      host = host.parentElement;
                    }
                    return true;
                  }
                  function paraText(para) {
                    if (!para || nestedIn(para)) return null;
                    var text = (para.innerText ||
                      para.textContent || '')
                      .replace(/\s+/g, ' ').trim();
                    if (!text) return null;
                    return text.length > 100000 ?
                      text.slice(0, 100000) : text;
                  }
                  function messageParas(root) {
                    var els = (root || document).querySelectorAll(
                      '[data-message-author-role] p');
                    var top = [];
                    for (var i = 0; i < els.length; i++) {
                      if (paraText(els[i])) top.push(els[i]);
                    }
                    return top;
                  }
                  var cur = liveCursor();
                  if (cur) {
                    var node = cur;
                    while (node && node !== document.body) {
                      if ((node.tagName || '').toLowerCase() === 'p') {
                        var own = paraText(node);
                        if (own) return own;
                        break;
                      }
                      node = node.parentElement || node.parentNode;
                    }
                    if (cur.querySelectorAll) {
                      var inCur = cur.querySelectorAll('p');
                      for (var i = 0; i < inCur.length; i++) {
                        var inText = paraText(inCur[i]);
                        if (inText) return inText;
                      }
                    }
                  }
                  var paras = messageParas(document);
                  var best = null, bestScore = 0;
                  for (var j = 0; j < paras.length; j++) {
                    if (!visible(paras[j])) continue;
                    var r = paras[j].getBoundingClientRect();
                    var score = Math.min(r.bottom, window.innerHeight) -
                      Math.max(r.top, 0);
                    if (score > bestScore) {
                      bestScore = score; best = paras[j];
                    }
                  }
                  if (best) return paraText(best);
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (turns.length) {
                    var inTurn = messageParas(
                      turns[turns.length - 1]);
                    if (inTurn.length) {
                      return paraText(inTurn[inTurn.length - 1]);
                    }
                  }
                  if (paras.length) {
                    return paraText(paras[paras.length - 1]);
                  }
                  return null;
                },
                formulaText: function () {
                  // One formula as LaTeX source: the highlighted
                  // one, else a highlighted message's first, else
                  // the one most on screen, else the newest
                  // reply's last. The rendered symbols copy as
                  // garble, so the source the page keeps beside
                  // them (KaTeX annotation, MathML alttext, or a
                  // MathJax script) is what gets taken, wrapped
                  // in dollar signs as written.
                  function texOf(el) {
                    if (!el) return null;
                    var tex = null;
                    var ann = el.querySelector ?
                      el.querySelector(
                        'annotation[encoding="application/x-tex"]') :
                      null;
                    if (ann) tex = ann.textContent || '';
                    if (!tex && el.getAttribute) {
                      tex = el.getAttribute('alttext') || '';
                    }
                    if (!tex && (el.tagName || '').toLowerCase() ===
                        'script') {
                      tex = el.textContent || '';
                    }
                    tex = (tex || '').trim();
                    if (!tex) return null;
                    if (tex.charAt(0) === '$') {
                      return tex.length > 100000 ?
                        tex.slice(0, 100000) : tex;
                    }
                    var display = false;
                    var node = el;
                    while (node && node !== document.body) {
                      var cls = ' ' + (node.className || '') + ' ';
                      if (cls.indexOf(' katex-display ') >= 0 ||
                          cls.indexOf(' math-display ') >= 0) {
                        display = true;
                        break;
                      }
                      if (node.getAttribute &&
                          node.getAttribute('data-message-author-role')) {
                        break;
                      }
                      node = node.parentElement;
                    }
                    var wrapped = display ?
                      '$$' + tex + '$$' : '$' + tex + '$';
                    return wrapped.length > 100000 ?
                      wrapped.slice(0, 100000) : wrapped;
                  }
                  function messageFormulas(root) {
                    var els = (root || document).querySelectorAll(
                      '[data-message-author-role] .katex,' +
                      '[data-message-author-role] math[alttext],' +
                      '[data-message-author-role] ' +
                      'script[type^="math/tex"]');
                    var top = [];
                    for (var i = 0; i < els.length; i++) {
                      var el = els[i];
                      // A math element inside a KaTeX block is
                      // that same formula, not a second one.
                      var host = el.parentElement;
                      var insideKatex = false;
                      while (host) {
                        var cls = ' ' + (host.className || '') + ' ';
                        if (cls.indexOf(' katex ') >= 0) {
                          insideKatex = true;
                          break;
                        }
                        if (host.getAttribute &&
                            host.getAttribute(
                              'data-message-author-role')) break;
                        host = host.parentElement;
                      }
                      if (!insideKatex && texOf(el)) top.push(el);
                    }
                    return top;
                  }
                  var cur = liveCursor();
                  if (cur) {
                    var node = cur;
                    while (node && node !== document.body) {
                      var own = texOf(node);
                      var cls = ' ' + (node.className || '') + ' ';
                      if (own && (cls.indexOf(' katex ') >= 0 ||
                          (node.tagName || '').toLowerCase() ===
                            'math')) {
                        return own;
                      }
                      node = node.parentElement || node.parentNode;
                    }
                    if (cur.querySelectorAll) {
                      var inCur = messageFormulas(cur);
                      // messageFormulas scopes to messages; a
                      // highlighted message is itself the root,
                      // so fall back to its own descendants.
                      if (!inCur.length) {
                        var raw = cur.querySelectorAll(
                          '.katex, math[alttext]');
                        for (var q = 0; q < raw.length; q++) {
                          var rawText = texOf(raw[q]);
                          if (rawText) return rawText;
                        }
                      } else {
                        return texOf(inCur[0]);
                      }
                    }
                  }
                  var formulas = messageFormulas(document);
                  var best = null, bestScore = 0;
                  for (var j = 0; j < formulas.length; j++) {
                    if (!visible(formulas[j])) continue;
                    var r = formulas[j].getBoundingClientRect();
                    var score = Math.min(r.bottom, window.innerHeight) -
                      Math.max(r.top, 0);
                    if (score > bestScore) {
                      bestScore = score; best = formulas[j];
                    }
                  }
                  if (best) return texOf(best);
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (turns.length) {
                    var inTurn = messageFormulas(
                      turns[turns.length - 1]);
                    if (inTurn.length) {
                      return texOf(inTurn[inTurn.length - 1]);
                    }
                  }
                  if (formulas.length) {
                    return texOf(formulas[formulas.length - 1]);
                  }
                  return null;
                },
                headingText: function () {
                  // Just the heading line Copy section would start
                  // from: the highlighted heading, the section the
                  // cursor sits in, or a highlighted message's
                  // first heading; else the heading at the reading
                  // line, the first on screen, then the newest
                  // reply's first. Message headings only — page
                  // chrome is not a section of the conversation.
                  function isHeading(node) {
                    if (!node) return false;
                    var tag = (node.tagName || '').toLowerCase();
                    if (/^h[1-6]$/.test(tag)) return true;
                    return !!(node.getAttribute &&
                      node.getAttribute('role') === 'heading');
                  }
                  function clean(el) {
                    return (el.innerText || el.textContent || '')
                      .replace(/\s+/g, ' ').trim();
                  }
                  function messageOf(el) {
                    return el && el.closest ?
                      el.closest('[data-message-author-role]') : null;
                  }
                  var els = document.querySelectorAll(
                    'h1,h2,h3,h4,h5,h6,[role="heading"]');
                  var heads = [];
                  for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    if (!messageOf(el) || !visible(el) ||
                        !clean(el)) continue;
                    var nested = false;
                    for (var j = 0; j < heads.length; j++) {
                      if (heads[j].contains &&
                          heads[j].contains(el)) {
                        nested = true; break;
                      }
                    }
                    if (!nested) heads.push(el);
                  }
                  if (!heads.length) return null;
                  function textOf(head) {
                    var text = clean(head);
                    return text.length > 10000 ?
                      text.slice(0, 10000) : text;
                  }
                  var cur = liveCursor();
                  if (cur) {
                    var node = cur;
                    while (node && node !== document.body) {
                      if (isHeading(node) &&
                          heads.indexOf(node) >= 0) {
                        return textOf(node);
                      }
                      node = node.parentElement || node.parentNode;
                    }
                    var msg = (cur.getAttribute &&
                        cur.getAttribute('data-message-author-role')) ?
                      cur : messageOf(cur);
                    if (msg) {
                      var inMsg = heads.filter(function (h) {
                        return messageOf(h) === msg;
                      });
                      if (inMsg.length) {
                        if (cur === msg) return textOf(inMsg[0]);
                        var pick = inMsg[0];
                        for (var m = 0; m < inMsg.length; m++) {
                          var before = inMsg[m].compareDocumentPosition ?
                            (inMsg[m].compareDocumentPosition(cur) & 4) :
                            (inMsg[m].getBoundingClientRect().top <=
                              cur.getBoundingClientRect().top);
                          if (before) pick = inMsg[m];
                        }
                        return textOf(pick);
                      }
                    }
                  }
                  var atLine = null;
                  for (var a = 0; a < heads.length; a++) {
                    var hr = heads[a].getBoundingClientRect();
                    var mr = messageOf(heads[a])
                      .getBoundingClientRect();
                    if (hr.top <= 80 && mr.bottom > 0) atLine = heads[a];
                  }
                  if (atLine) return textOf(atLine);
                  for (var b = 0; b < heads.length; b++) {
                    var br = heads[b].getBoundingClientRect();
                    if (br.bottom > 0 && br.top < window.innerHeight) {
                      return textOf(heads[b]);
                    }
                  }
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (turns.length) {
                    var last = turns[turns.length - 1];
                    for (var t = 0; t < heads.length; t++) {
                      if (messageOf(heads[t]) === last) {
                        return textOf(heads[t]);
                      }
                    }
                  }
                  return textOf(heads[0]);
                },
                sectionText: function () {
                  // One section of a reply: its heading plus the
                  // blocks under it, stopping at the next heading
                  // at the same or a higher level (subsections ride
                  // along). Copy message takes the whole answer;
                  // this takes just the part being read. Only
                  // headings inside a message count — page chrome
                  // is not a section of the conversation.
                  function isHeading(node) {
                    if (!node) return false;
                    var tag = (node.tagName || '').toLowerCase();
                    if (/^h[1-6]$/.test(tag)) return true;
                    return !!(node.getAttribute &&
                      node.getAttribute('role') === 'heading');
                  }
                  function level(node) {
                    var tag = (node.tagName || '').toLowerCase();
                    if (/^h[1-6]$/.test(tag)) return Number(tag.slice(1));
                    var aria = node.getAttribute ?
                      Number(node.getAttribute('aria-level')) : 0;
                    return aria >= 1 && aria <= 6 ? aria : 2;
                  }
                  function clean(el) {
                    return (el.innerText || el.textContent || '')
                      .replace(/\s+/g, ' ').trim();
                  }
                  function messageOf(el) {
                    return el && el.closest ?
                      el.closest('[data-message-author-role]') : null;
                  }
                  function headings() {
                    var els = document.querySelectorAll(
                      'h1,h2,h3,h4,h5,h6,[role="heading"]');
                    var heads = [];
                    for (var i = 0; i < els.length; i++) {
                      var el = els[i];
                      if (!messageOf(el) || !visible(el) ||
                          !clean(el)) continue;
                      var nested = false;
                      for (var j = 0; j < heads.length; j++) {
                        if (heads[j].contains &&
                            heads[j].contains(el)) {
                          nested = true; break;
                        }
                      }
                      if (!nested) heads.push(el);
                    }
                    return heads;
                  }
                  function blockText(el) {
                    var tag = (el.tagName || '').toLowerCase();
                    if (tag === 'table') {
                      var rows = el.querySelectorAll ?
                        el.querySelectorAll('tr') : [];
                      var out = [];
                      for (var r = 0; r < rows.length; r++) {
                        var cells = rows[r].querySelectorAll ?
                          rows[r].querySelectorAll('th,td') : [];
                        var parts = [];
                        for (var c = 0; c < cells.length; c++) {
                          parts.push(clean(cells[c]));
                        }
                        if (parts.join('')) out.push(parts.join(' | '));
                      }
                      return out.join('\n');
                    }
                    if (tag === 'pre') {
                      var code = el.querySelector ?
                        el.querySelector('code') : null;
                      return ((code || el).textContent || '')
                        .replace(/\s+$/, '');
                    }
                    var lines = (el.innerText || el.textContent || '')
                      .split('\n').map(function (ln) {
                        return ln.replace(/\s+/g, ' ').trim();
                      }).filter(function (ln) { return ln; });
                    if (!lines.length) return '';
                    if (tag === 'blockquote') {
                      return lines.map(function (ln) {
                        return '> ' + ln;
                      }).join('\n');
                    }
                    if (tag === 'li') {
                      return lines.map(function (ln, idx) {
                        return (idx === 0 ? '- ' : '  ') + ln;
                      }).join('\n');
                    }
                    return lines.join('\n');
                  }
                  function extract(head) {
                    var msg = messageOf(head);
                    var lines = [clean(head)];
                    if (!msg || !msg.querySelectorAll) {
                      return lines[0] || null;
                    }
                    var els = msg.querySelectorAll('*');
                    var started = false, included = [];
                    for (var i = 0; i < els.length; i++) {
                      var el = els[i];
                      if (el === head) { started = true; continue; }
                      if (!started) continue;
                      if (head.contains && head.contains(el)) continue;
                      var covered = false;
                      for (var k = 0; k < included.length; k++) {
                        if (included[k].contains &&
                            included[k].contains(el)) {
                          covered = true; break;
                        }
                      }
                      if (covered) continue;
                      if (isHeading(el)) {
                        if (level(el) <= level(head)) break;
                        if (clean(el)) {
                          lines.push(clean(el));
                          included.push(el);
                        }
                        continue;
                      }
                      var tag = (el.tagName || '').toLowerCase();
                      if (['p', 'pre', 'blockquote', 'li', 'table']
                          .indexOf(tag) < 0) continue;
                      var text = blockText(el);
                      if (text && text.trim()) {
                        lines.push(text);
                        included.push(el);
                      }
                    }
                    var joined = lines.join('\n\n');
                    return joined.length > 100000 ?
                      joined.slice(0, 100000) : joined;
                  }
                  var heads = headings();
                  if (!heads.length) return null;
                  // Highlighted heading, the section the cursor
                  // sits in, or a highlighted message's first
                  // section.
                  var cur = liveCursor();
                  if (cur) {
                    var node = cur;
                    while (node && node !== document.body) {
                      if (isHeading(node) &&
                          heads.indexOf(node) >= 0) {
                        return extract(node);
                      }
                      node = node.parentElement || node.parentNode;
                    }
                    var msg = (cur.getAttribute &&
                        cur.getAttribute('data-message-author-role')) ?
                      cur : messageOf(cur);
                    if (msg) {
                      var inMsg = heads.filter(function (h) {
                        return messageOf(h) === msg;
                      });
                      if (inMsg.length) {
                        if (cur === msg) return extract(inMsg[0]);
                        var pick = inMsg[0];
                        for (var i = 0; i < inMsg.length; i++) {
                          var before = inMsg[i].compareDocumentPosition ?
                            (inMsg[i].compareDocumentPosition(cur) & 4) :
                            (inMsg[i].getBoundingClientRect().top <=
                              cur.getBoundingClientRect().top);
                          if (before) pick = inMsg[i];
                        }
                        return extract(pick);
                      }
                    }
                  }
                  // Else the section at the reading line, then the
                  // first heading on screen, then the newest
                  // reply's first section.
                  var atLine = null;
                  for (var a = 0; a < heads.length; a++) {
                    var hr = heads[a].getBoundingClientRect();
                    var mr = messageOf(heads[a])
                      .getBoundingClientRect();
                    if (hr.top <= 80 && mr.bottom > 0) atLine = heads[a];
                  }
                  if (atLine) return extract(atLine);
                  for (var b = 0; b < heads.length; b++) {
                    var br = heads[b].getBoundingClientRect();
                    if (br.bottom > 0 && br.top < window.innerHeight) {
                      return extract(heads[b]);
                    }
                  }
                  var turns = document.querySelectorAll(
                    '[data-message-author-role="assistant"]');
                  if (turns.length) {
                    var last = turns[turns.length - 1];
                    for (var t = 0; t < heads.length; t++) {
                      if (messageOf(heads[t]) === last) {
                        return extract(heads[t]);
                      }
                    }
                  }
                  return extract(heads[0]);
                },
                highlightedLink: function () {
                  // Only the link under the orange cursor (stepped
                  // onto it, or onto something inside it): copying
                  // some other link the user never chose would be a
                  // silent wrong answer. Script/data addresses are
                  // page machinery, not links to take away.
                  var cur = liveCursor();
                  if (!cur) return null;
                  var link = null;
                  if ((cur.tagName || '').toLowerCase() === 'a' &&
                      cur.href) {
                    link = cur;
                  } else if (cur.closest) {
                    link = cur.closest('a[href]');
                  }
                  if (!link || !link.href) return null;
                  var href = String(link.href);
                  if (!/^(https?|mailto|tel):/i.test(href)) return null;
                  return href.length > 100000 ? null : href;
                },
                currentImageSrc: function () {
                  var cur = liveCursor();
                  if (cur) {
                    if ((cur.tagName || '').toLowerCase() === 'img') {
                      var own = imageSrc(cur);
                      if (own) return own;
                    }
                    // Highlighted link/button wrapping a picture: that one.
                    if (cur.querySelector) {
                      var inner = cur.querySelector('img');
                      var innerSrc = imageSrc(inner);
                      if (innerSrc) return innerSrc;
                    }
                  }
                  var imgs = document.querySelectorAll('img');
                  var best = null, bestArea = 0;
                  var fallback = null, fallbackArea = 0;
                  for (var i = 0; i < imgs.length; i++) {
                    var img = imgs[i];
                    if (!imageSrc(img) || !visible(img)) continue;
                    var r = img.getBoundingClientRect();
                    if (r.width < 48 || r.height < 48) continue;
                    var area = r.width * r.height;
                    if (area > fallbackArea) { fallbackArea = area; fallback = img; }
                    if (r.bottom < 0 || r.top > window.innerHeight) continue;
                    if (area > bestArea) { bestArea = area; best = img; }
                  }
                  return imageSrc(best || fallback);
                }
              };
            })();
        """.trimIndent()
    }
}

/**
 * Google sometimes refuses sign-in inside a WebView ("This browser or app
 * may not be secure"). That dead end gives a keypad user no next step, so
 * when the accounts.google.com page shows the block, say so once per app
 * run and offer the way out: back, then email sign-in. Checked from both
 * the main WebView and sign-in popups, after a short delay because the
 * Google page renders its message with JS after onPageFinished.
 */
internal object GoogleSignInGuard {

    private var shownThisRun = false

    fun check(activity: MainActivity, view: WebView, url: String?) {
        if (shownThisRun || url == null) return
        val host = try {
            Uri.parse(url).host
        } catch (t: Throwable) {
            null
        }
        if (host != "accounts.google.com") return
        view.postDelayed({
            if (!shownThisRun && !activity.isFinishing && !activity.isDestroyed) {
                view.evaluateJavascript(BLOCKED_CHECK_JS) { value ->
                    if (value == "true" && !shownThisRun &&
                        !activity.isFinishing && !activity.isDestroyed
                    ) {
                        shownThisRun = true
                        val dialog = MaterialAlertDialogBuilder(activity)
                            .setTitle(R.string.signin_blocked_title)
                            .setMessage(R.string.signin_blocked_body)
                            .setPositiveButton(R.string.signin_blocked_go_back) { _, _ ->
                                if (view.canGoBack()) view.goBack()
                                else activity.handleBackKey()
                            }
                            .setNegativeButton(R.string.signin_blocked_stay, null)
                            .create()
                        dialog.rightSoftkeyIsBack()
                        dialog.show()
                        // Stay starts focused: this dialog appears
                        // unasked, so Center by reflex must not
                        // navigate away from the sign-in page.
                        dialog.focusNegativeButton()
                    }
                }
            }
        }, CHECK_DELAY_MS)
    }

    private const val CHECK_DELAY_MS = 1_500L

    private val BLOCKED_CHECK_JS = """
        (function () {
          var t = ((document.body && document.body.innerText) || '').toLowerCase();
          return t.indexOf('browser or app may not be secure') >= 0 ||
            t.indexOf('disallowed_useragent') >= 0 ||
            t.indexOf("couldn't sign you in") >= 0;
        })();
    """.trimIndent()
}
