package org.webgpt.app

import android.app.Application
import android.util.Log
import org.webgpt.app.webview.CrashTracker
import org.webgpt.app.webview.Hooker
import org.webgpt.app.webview.WebViewUtil

/**
 * Application subclass.
 *
 * The WebView switcher MUST be initialized here, before any Activity can
 * construct a WebView. Android's WebViewFactory loads the WebView
 * implementation lazily on the first `WebView(ctx)` call. After that the
 * provider is locked in for the process and only a process kill can change it.
 *
 * Boot order:
 *  1. [WebViewUtil.init] captures the default provider, reads the user's choice
 *     and installs the ServiceManager hook if a custom provider is selected.
 *  2. [Hooker.hookPackageManager] is always installed.
 *  3. [Hooker.hookInstallContentProviders] runs only when "Optimize WebView
 *     performance" is on, so the chosen WebView gets GPU blocklist bypass and
 *     SurfaceControl.
 *  4. [CrashTracker.init] bumps the crash counter. It is reset after the first
 *     successful page load.
 *
 * The hooks log and swallow their own failures, so no extra try/catch is needed
 * around them.
 */
class App : Application() {

    override fun onCreate() {
        super.onCreate()

        // No-op below API 26: WebView.getCurrentWebViewPackage() does not exist there.
        runCatching { WebViewUtil.init(applicationContext) }
            .onFailure { Log.e(TAG, "WebViewUtil.init failed", it) }

        Hooker.hookPackageManager(applicationContext)

        if (appPrefs.getBoolean(PREF_WEBVIEW_OPTIMIZE, false)) {
            Hooker.hookInstallContentProviders(applicationContext)
        }

        CrashTracker.init(applicationContext)
    }

    companion object {
        private const val TAG = SiteConfig.LOG_TAG
        const val PREFS_NAME = "webgpt_prefs"

        // Written (never read) by restartApp() just before it kills the
        // process: committing one changed value writes the whole prefs
        // file synchronously, flushing every apply() still queued for
        // disk -- menu toggles included -- so none die with the process.
        const val PREF_RESTART_FLUSH = "restart_flush_at"
        const val PREF_WEBVIEW_OPTIMIZE = "webview_optimize"
        const val PREF_LOADING_PROGRESS = "loading_progress"
        const val PREF_MULTITAP = "multitap_typing"
        const val PREF_TEXT_ZOOM = "text_zoom"
        const val PREF_PAGE_ZOOM = "page_zoom"
        const val PREF_SCROLL_AMOUNT = "scroll_amount"
        const val PREF_KEEP_SCREEN_ON = "keep_screen_on"
        const val PREF_SCREEN_BRIGHTNESS = "screen_brightness"
        const val PREF_BUZZ_ON_REPLY = "buzz_on_reply"
        const val PREF_AUTO_READ_REPLY = "auto_read_reply"
        const val PREF_BIG_HIGHLIGHT = "big_highlight"
        const val PREF_HIGHLIGHT_COLOR = "highlight_color"
        const val PREF_READING_SPEED = "reading_speed"
        const val PREF_READING_PITCH = "reading_pitch"
        const val PREF_RECENT_ACTIONS = "recent_menu_actions"
        const val PREF_KEPT_DRAFT = "kept_draft"
        const val PREF_CHAT_BOOKMARKS = "chat_bookmarks"
        const val PREF_LAST_CHAT = "last_chat_url"
        const val PREF_REOPEN_LAST_CHAT = "reopen_last_chat"
        const val PREF_LAST_SAVED_FILE = "last_saved_file"
        const val PREF_VOLUME_SCROLL = "volume_keys_scroll"
        const val PREF_SCREEN_PRIVACY = "hide_chat_in_screenshots"
        const val PREF_LOAD_IMAGES = "load_page_images"
        const val PREF_MEDIA_AUTOPLAY = "media_autoplay"
        const val PREF_SAVED_COPIES_FIRST = "saved_copies_first"
        const val PREF_DESKTOP_SITE = "desktop_site"
        const val PREF_HIDE_STATUS_BAR = "hide_status_bar"
        const val PREF_LOCK_UPRIGHT = "lock_upright"
        const val PREF_HIDE_SCROLL_BARS = "hide_scroll_bars"
        const val PREF_CALM_MOTION = "calm_page_motion"
        const val PREF_LINE_SPACING = "line_spacing"
        const val PREF_UNDERLINE_LINKS = "underline_links"
        const val PREF_WRAP_CODE_LINES = "wrap_code_lines"
        const val PREF_BOLD_MESSAGE_TEXT = "bold_message_text"
        const val PREF_FIT_TABLES = "fit_tables_to_screen"
        const val PREF_FIT_PICTURES = "fit_pictures_to_screen"
        const val PREF_SPACE_PARAGRAPHS = "space_paragraphs_apart"
        const val PREF_OUTLINE_MESSAGES = "outline_each_message"
        const val PREF_BIGGER_CODE_TEXT = "bigger_code_text"
        const val PREF_WIDEN_MESSAGES = "widen_messages_to_screen"
        const val PREF_FOLD_LONG_WORDS = "fold_long_words_in_messages"
        const val PREF_HIDE_PAGE_HEADER = "hide_page_header"
        const val PREF_DIM_PICTURES = "dim_pictures_in_messages"
        const val PREF_SHADE_REPLIES = "shade_replies_in_chat"
        const val PREF_BIGGER_HEADINGS = "bigger_headings_in_messages"
        const val PREF_SHADE_TABLE_HEADINGS = "shade_table_headings_in_messages"
        const val PREF_STRIPE_TABLE_ROWS = "stripe_table_rows_in_messages"
        const val PREF_STICKY_TABLE_HEADINGS = "sticky_table_headings_in_messages"
        const val PREF_TABLE_GRID_LINES = "table_grid_lines_in_messages"
        const val PREF_PAD_TABLE_CELLS = "pad_table_cells_in_messages"
        const val PREF_STICKY_TABLE_FIRST_COLUMN =
            "sticky_table_first_column_in_messages"
        const val PREF_TOP_ALIGN_TABLE_CELLS =
            "top_align_table_cells_in_messages"
        const val PREF_BOLD_TABLE_FIRST_COLUMN =
            "bold_table_first_column_in_messages"
        const val PREF_BIGGER_TABLE_TEXT = "bigger_table_text_in_messages"
        const val PREF_ONE_LINE_TABLE_CELLS =
            "one_line_table_cells_in_messages"
        const val PREF_TABULAR_TABLE_NUMBERS =
            "tabular_table_numbers_in_messages"
        const val PREF_LEFT_ALIGN_TABLE_CELLS =
            "left_align_table_cells_in_messages"
        const val PREF_ROOMIER_TABLE_ROWS =
            "roomier_table_rows_in_messages"
        const val PREF_SPACE_LIST_ITEMS =
            "space_list_items_in_messages"
        const val PREF_INDENT_NESTED_LISTS =
            "indent_nested_lists_in_messages"
        const val PREF_STRIPE_LIST_ITEMS =
            "stripe_list_items_in_messages"
        const val PREF_BIGGER_LIST_MARKERS =
            "bigger_list_markers_in_messages"
        const val PREF_RULE_BETWEEN_LIST_ITEMS =
            "rule_between_list_items_in_messages"
        const val PREF_BAR_BESIDE_QUOTES =
            "bar_beside_quotes_in_messages"
        const val PREF_SHADE_QUOTES =
            "shade_quotes_in_messages"
        const val PREF_ITALIC_QUOTES =
            "italic_quotes_in_messages"
        const val PREF_BIGGER_QUOTES =
            "bigger_quotes_in_messages"
        const val PREF_SPACE_AROUND_QUOTES =
            "space_around_quotes_in_messages"
        const val PREF_BOLD_QUOTES =
            "bold_quotes_in_messages"
        const val PREF_INDENT_QUOTES =
            "indent_quotes_in_messages"
        const val PREF_PAD_INSIDE_QUOTES =
            "pad_inside_quotes_in_messages"
        const val PREF_OUTLINE_QUOTES =
            "outline_quotes_in_messages"
        const val PREF_LINE_UNDER_QUOTES =
            "line_under_quotes_in_messages"
        const val PREF_LINE_ABOVE_QUOTES =
            "line_above_quotes_in_messages"
        const val PREF_ROUND_CORNERS_QUOTES =
            "round_corners_quotes_in_messages"
        const val PREF_SHADOW_UNDER_QUOTES =
            "shadow_under_quotes_in_messages"
        const val PREF_SHADE_CODE_BLOCKS =
            "shade_code_blocks_in_messages"
        const val PREF_OUTLINE_CODE_BLOCKS =
            "outline_code_blocks_in_messages"
        const val PREF_SHADOW_CODE_BLOCKS =
            "shadow_code_blocks_in_messages"
        const val PREF_SPACE_AROUND_CODE_BLOCKS =
            "space_around_code_blocks_in_messages"
        const val PREF_PAD_INSIDE_CODE_BLOCKS =
            "pad_inside_code_blocks_in_messages"
        const val PREF_ROUND_CORNERS_CODE_BLOCKS =
            "round_corners_code_blocks_in_messages"
        const val PREF_INDENT_CODE_BLOCKS =
            "indent_code_blocks_in_messages"
        const val PREF_BAR_BESIDE_CODE_BLOCKS =
            "bar_beside_code_blocks_in_messages"
        const val PREF_LINE_UNDER_CODE_BLOCKS =
            "line_under_code_blocks_in_messages"
        const val PREF_LINE_ABOVE_CODE_BLOCKS =
            "line_above_code_blocks_in_messages"
        const val PREF_RIGHT_LINE_CODE_BLOCKS =
            "right_line_code_blocks_in_messages"
        const val PREF_SPACE_ABOVE_HEADINGS =
            "space_above_headings_in_messages"
        const val PREF_SPACE_BELOW_HEADINGS =
            "space_below_headings_in_messages"
        const val PREF_LINE_UNDER_HEADINGS =
            "line_under_headings_in_messages"
        const val PREF_LINE_ABOVE_HEADINGS =
            "line_above_headings_in_messages"
        const val PREF_BAR_BESIDE_HEADINGS =
            "bar_beside_headings_in_messages"
        const val PREF_RIGHT_LINE_HEADINGS =
            "right_line_headings_in_messages"
        const val PREF_OUTLINE_HEADINGS =
            "outline_headings_in_messages"
        const val PREF_SHADE_HEADINGS =
            "shade_headings_in_messages"
        const val PREF_SHADOW_HEADINGS =
            "shadow_headings_in_messages"
        const val PREF_CENTER_HEADINGS =
            "center_headings_in_messages"
        const val PREF_UNDERLINE_HEADINGS =
            "underline_headings_in_messages"
        const val PREF_UPPERCASE_HEADINGS =
            "uppercase_headings_in_messages"
        const val PREF_SPACE_HEADING_LETTERS =
            "space_heading_letters_in_messages"
        const val PREF_ITALIC_HEADINGS =
            "italic_headings_in_messages"
        const val PREF_BOLD_HEADINGS =
            "bold_headings_in_messages"
        const val PREF_PAD_INSIDE_HEADINGS =
            "pad_inside_headings_in_messages"
        const val PREF_ROUND_CORNERS_HEADINGS =
            "round_corners_headings_in_messages"
        const val PREF_INDENT_HEADINGS =
            "indent_headings_in_messages"
        const val PREF_SPACE_HEADING_WORDS =
            "space_heading_words_in_messages"
    }
}
