package org.webgpt.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import org.webgpt.app.webview.CrashTracker
import org.webgpt.app.webview.WebViewManagerDialog
import org.webgpt.app.webview.WebViewUtil
import org.webgpt.app.webview.WelcomeDialog
import java.util.Locale

class MainActivity : Activity() {

    internal lateinit var webView: WebView
        private set

    /** Null until onCreate has built the UI (the activity can receive intents before that). */
    internal val webViewOrNull: WebView?
        get() = if (::webView.isInitialized) webView else null

    internal lateinit var rootLayout: ViewGroup
        private set

    internal lateinit var loadingScreen: LoadingScreen
        private set

    /** The page fullscreen view (video) currently on screen, if any. */
    private var fullscreenView: View? = null

    /** True while a page fullscreen view (video) is on screen. */
    internal val isFullscreenUp: Boolean
        get() = fullscreenView != null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var fullscreenOwner: WebView? = null
    private var savedSystemUiVisibility: Int? = null

    /** Masks the black flash when the GPU surface is recreated on resume. Null if it could not be attached. */
    internal var resumeSnapshot: ResumeSnapshot? = null
        private set

    /**
     * True once the initial page load has completed and the loading overlay has
     * started fading out. After that, SPA navigations (which still fire
     * onPageStarted/onPageFinished, e.g. ChatGPT's settings tabs) must NOT show
     * the loading overlay again.
     */
    internal var initialLoadComplete = false

    /**
     * True for the first home load of a share launch: sharing into
     * FlipGPT starts fresh (see LastChat) but must not forget the
     * chat that was left, so WebClients skips that one clearing.
     */
    internal var preserveLastChatOnHome = false

    /**
     * True from a local sign-out (menu, Sign out on this phone)
     * until the signed-out page finishes loading: clearing the
     * Back trail before that load would leave the signed-in chat
     * one Back press away, so WebClients clears it on finish.
     */
    internal var clearHistoryWhenSignOutPageFinishes = false

    internal val share = ShareHandler(this)

    /** Popup windows (sign-in chain, share menus, external links). */
    internal val popups = PopupManager(this)

    /** File picker, camera capture and the permission prompts that go with them. */
    internal val fileChooser = FileChooser(this)

    /** Camera and microphone requests from the site. */
    internal val webPermissions = WebPermissions(this)

    // These keep state across a renderer crash, so they are created once and
    // re-attached to the replacement WebView.
    private val webClients = WebClients(this)
    internal val downloads = Downloads(this)
    internal val imageActions = ImageActions(this)

    /** D-pad / softkey layer: keypad phones have no touch or long-press. */
    internal val keypad = KeypadLayer(this, imageActions)

    /** Pairs the global JavaScript-timer pause with onPause/onResume. */
    private val pageTimers = PageTimers()

    /** Tells a real night-mode flip from other configuration changes. */
    private val nightFlip = NightFlip()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Before the splash and any content: with privacy on, no
        // frame of the chat may reach a screenshot or the
        // recent-apps thumbnail (see ScreenPrivacy).
        applyScreenPrivacy()
        // Seed the tracker with the mode the first colors are
        // painted in, so onConfigurationChanged only recolors on
        // a genuine flip away from it.
        nightFlip.observe(isDarkMode)

        installSplash()
        if (isFinishing) return
        if (relayForeignTaskShare()) return
        if (!passesWebViewPreLaunchChecks()) return

        setContentView(R.layout.activity_main)
        applyKeepScreenOn()
        applyScreenBrightness()
        applyHideStatusBar()
        applyLockUpright()

        webView = findViewById(R.id.activity_main_webview)
        rootLayout = webView.parent as ViewGroup
        loadingScreen = LoadingScreen(this)
        // Bar visibility follows the Settings toggle; re-synced whenever the loading screen appears.
        loadingScreen.syncProgressBar()

        // Pin window and root backgrounds to the colors the page uses. Without
        // this, the one-frame GPU-surface gap on resume shows the theme's pure
        // black colorBackground through the transparent root: the "black flash".
        // The snapshot overlay is a stronger mask but races PixelCopy's async callback.
        applyBackgroundColors()
        applySystemBarColors()

        logDisplayModes()
        resumeSnapshot = ResumeSnapshot.attachTo(this)

        loadingScreen.updateLogoForTheme()
        loadingScreen.startLogoAnimation()

        // Also called again if the renderer ever dies (see recreateMainWebView).
        setupMainWebView()

        CacheCleaner.sweep(this)
        WelcomeDialog.showIfNeeded(this)

        val restored = savedInstanceState != null && restoreWebViewState(savedInstanceState)
        if (!restored) {
            // Reopen the chat that was left (see LastChat); a share
            // into the app always starts fresh so it can never land
            // in an old conversation by accident.
            val shareIntent = intent?.action == Intent.ACTION_SEND ||
                intent?.action == Intent.ACTION_SEND_MULTIPLE ||
                intent?.action == Intent.ACTION_PROCESS_TEXT
            // The launcher's New chat shortcut starts fresh like
            // a share does, and likewise must not forget the chat
            // that was left. Only honoured here when nothing was
            // restored (this branch): after process death the
            // shortcut is still the task's base intent, and
            // replaying it would throw away the restored chat.
            val newChatShortcut = AppShortcut.isNewChat(intent?.action)
            preserveLastChatOnHome = shareIntent || newChatShortcut
            // A ChatGPT link tapped in another app opens that
            // chat/share here instead of the remembered one
            // (IncomingLink decides what may load).
            val incoming = IncomingLink.target(
                intent?.action, intent?.dataString,
            )
            webView.loadSiteUrl(
                incoming ?: if (newChatShortcut) {
                    SiteConfig.HOME_URL
                } else {
                    LastChat.launchTarget(
                        appPrefs.getString(App.PREF_LAST_CHAT, null),
                        appPrefs.getBoolean(App.PREF_REOPEN_LAST_CHAT, true),
                        shareIntent,
                    )
                }
            )
            // Handled after the initial load starts, so shared text does not trigger a second
            // navigation. Skipped when restored: the launch intent is stale, and re-processing it
            // after a rotation or process restart would re-copy an old share to the clipboard.
            share.handleShareIntent(intent)
        }
    }

    /**
     * Keep-screen-on (menu toggle): a long reply, read-aloud, or slow
     * keypad typing can outlast the phone's sleep timer, and a flip
     * phone gives no touch to wake it with. Off by default; when on,
     * the flag holds only while this window is in front, so closing
     * the flip or leaving the app still lets the phone sleep.
     */
    internal fun keepScreenOnEnabled(): Boolean =
        appPrefs.getBoolean(App.PREF_KEEP_SCREEN_ON, false)

    internal fun setKeepScreenOn(enabled: Boolean) {
        appPrefs.edit().putBoolean(App.PREF_KEEP_SCREEN_ON, enabled).apply()
        applyKeepScreenOn()
    }

    private fun applyKeepScreenOn() {
        // A fullscreen video keeps the screen lit even when the
        // menu choice is off; leaving fullscreen hands the choice
        // back to the menu setting.
        if (keepScreenOnEnabled() || fullscreenView != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /**
     * Screen brightness (menu step): the phone slider is a touch
     * control, so the menu cycles a window-only override instead.
     * It holds only while FlipGPT is in front and never changes the
     * phone's own brightness setting; the lowest step hands the
     * screen back to that setting.
     */
    internal fun screenBrightnessLevel(): Int = ScreenBrightness.sanitize(
        appPrefs.getInt(App.PREF_SCREEN_BRIGHTNESS, ScreenBrightness.DEFAULT)
    )

    internal fun setScreenBrightness(level: Int) {
        appPrefs.edit()
            .putInt(App.PREF_SCREEN_BRIGHTNESS, ScreenBrightness.sanitize(level))
            .apply()
        applyScreenBrightness()
    }

    private fun applyScreenBrightness() {
        val params = window.attributes
        params.screenBrightness =
            ScreenBrightness.windowValue(screenBrightnessLevel())
        window.attributes = params
    }

    /**
     * Hide status bar (menu toggle): the clock/battery bar takes a
     * strip of an already small 480x800 screen, and every line of a
     * reply matters when scrolling is by keypress. Off by default;
     * when on, the flag holds only while this window is in front,
     * and the left-softkey menu still opens to turn it back off.
     */
    internal fun hideStatusBarEnabled(): Boolean =
        appPrefs.getBoolean(App.PREF_HIDE_STATUS_BAR, false)

    internal fun setHideStatusBar(enabled: Boolean) {
        appPrefs.edit().putBoolean(App.PREF_HIDE_STATUS_BAR, enabled).apply()
        applyHideStatusBar()
    }

    private fun applyHideStatusBar() {
        if (hideStatusBarEnabled()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }

    internal fun screenPrivacyEnabled(): Boolean =
        appPrefs.getBoolean(App.PREF_SCREEN_PRIVACY, false)

    /**
     * Hide chat in screenshots (Settings switch): FLAG_SECURE
     * blocks screenshots/recording and blanks the recent-apps
     * thumbnail. Off by default; re-read on resume so flipping
     * the switch in Settings applies on return, no restart.
     */
    private fun applyScreenPrivacy() {
        val secure = window.attributes.flags and
            WindowManager.LayoutParams.FLAG_SECURE != 0
        when (ScreenPrivacy.action(screenPrivacyEnabled(), secure)) {
            ScreenPrivacy.Action.SET ->
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            ScreenPrivacy.Action.CLEAR ->
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            ScreenPrivacy.Action.NONE -> Unit
        }
    }

    /**
     * Lock screen upright (menu toggle): a page that rotates when
     * the phone tilts puts the chat sideways while the D-pad stays
     * where it is, so Up no longer means up on screen. Off by
     * default (the screen follows the phone as before); when on,
     * FlipGPT stays portrait, matching the keypad. Turning it off
     * hands rotation back to the phone setting.
     */
    internal fun lockUprightEnabled(): Boolean =
        appPrefs.getBoolean(App.PREF_LOCK_UPRIGHT, false)

    internal fun setLockUpright(enabled: Boolean) {
        appPrefs.edit().putBoolean(App.PREF_LOCK_UPRIGHT, enabled).apply()
        applyLockUpright()
    }

    private fun applyLockUpright() {
        requestedOrientation = if (lockUprightEnabled()) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /**
     * Hide page scroll bars (menu toggle): the bars overlay the
     * edge of an already narrow 480-wide screen, covering the
     * ends of lines and table columns, and on a keypad they
     * cannot be dragged anyway -- D-pad scrolling and Where am
     * I carry the position. Off by default, so the bars show as
     * before; when on, they hide on the main page and any open
     * popup, popups copy the choice at creation, and launch
     * (and a renderer-crash replacement view) applies the
     * remembered choice.
     */
    internal fun hideScrollBarsEnabled(): Boolean =
        appPrefs.getBoolean(App.PREF_HIDE_SCROLL_BARS, false)

    internal fun setHideScrollBars(enabled: Boolean) {
        appPrefs.edit().putBoolean(App.PREF_HIDE_SCROLL_BARS, enabled).apply()
        applyHideScrollBars()
    }

    private fun applyHideScrollBars() {
        val show = !hideScrollBarsEnabled()
        webViewOrNull?.let {
            it.isVerticalScrollBarEnabled = show
            it.isHorizontalScrollBarEnabled = show
        }
        popups.topPopup()?.let {
            it.isVerticalScrollBarEnabled = show
            it.isHorizontalScrollBarEnabled = show
        }
    }

    /**
     * Android 12+ shows a system splash screen. Its exit is a 300 ms crossfade
     * into the loading screen, which is painted in the same background color, so
     * the only visible change is the logo fading in. Without a listener some OEMs
     * play their own exit animation (an icon that zooms to fill the screen).
     * Below Android 12 only the theme swap from Theme.AppSplash to AppTheme applies.
     */
    private fun installSplash() {
        val splash = installSplashScreen()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        splash.setOnExitAnimationListener(object : SplashScreen.OnExitAnimationListener {
            override fun onSplashScreenExit(splashScreenViewProvider: SplashScreenViewProvider) {
                ObjectAnimator.ofFloat(splashScreenViewProvider.view, View.ALPHA, 1f, 0f).apply {
                    duration = SPLASH_FADE_MS
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            // The system expects the app to remove the view itself.
                            splashScreenViewProvider.remove()
                        }
                    })
                    start()
                }
            }
        })
    }

    /**
     * Safety net. Shares arrive at [ShareRelayActivity] directly (it holds the share
     * intent filters), so none should reach this activity inside another task. One
     * that still does, such as an explicit start or a stale share shortcut, is
     * detected by "not the root of our task" and handed to the relay, which forwards
     * it into our own task once it is resumed (see its documentation for why the
     * order matters).
     * Shares with a file stream are excluded: the intent wrapped here carries no
     * URI grant for the relay to forward.
     *
     * @return true if the relay took over and this instance finished.
     */
    private fun relayForeignTaskShare(): Boolean {
        val boot = intent ?: return false
        if (boot.getBooleanExtra(ShareRelayActivity.EXTRA_RELAUNCHED, false) ||
            isTaskRoot ||
            boot.streamUri() != null
        ) {
            return false
        }
        return try {
            // Same task, no flags: a plain start the system always honors.
            startActivity(
                Intent(this, ShareRelayActivity::class.java)
                    .putExtra(ShareRelayActivity.EXTRA_SHARE_INTENT, boot)
            )
            finish()
            true
        } catch (t: Throwable) {
            // Never expected. Boot normally in this task: visible and functional, if in the wrong task.
            Log.e(TAG, "share relay start failed; booting in place", t)
            false
        }
    }

    /**
     * WebView switcher checks that run before any UI is built.
     *  1. A WebView too old for DOCUMENT_START_SCRIPT opens the WebView Manager
     *     non-cancelable. The user must pick or install a newer one.
     *  2. If the last launches all crashed, the chosen WebView is assumed broken
     *     on this device and the user is sent to Settings to pick another.
     *
     * @return false if the checks took over and onCreate must stop.
     */
    private fun passesWebViewPreLaunchChecks(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true

        if (!WebViewUtil.isSupported()) {
            lateinit var dialog: WebViewManagerDialog
            dialog = WebViewManagerDialog(this) {
                if (dialog.changedWebView()) restartApp() else finish()
            }
            dialog.setCancelable(false)
            dialog.show()
            return false
        }

        if (CrashTracker.hasCrashes()) {
            Log.w(TAG, "Crash threshold reached; bouncing to WebView Manager")
            Toast.makeText(this, R.string.webview_pick_another, Toast.LENGTH_LONG).show()
            CrashTracker.reset()
            startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return false
        }
        return true
    }

    /**
     * Restores the WebView's back/forward list after the activity was recreated
     * or the process killed, so the open conversation survives. The page is
     * navigated again explicitly because restoreState alone loads without the
     * extra headers, which trips ChatGPT's "install the app" banner.
     *
     * @return true if a valid history was restored.
     */
    private fun restoreWebViewState(saved: Bundle): Boolean = try {
        val history = webView.restoreState(saved)
        val url = history?.currentItem?.url
        // A blob:, about: or data: current entry cannot be loaded again, so it does not
        // count as restored: the caller then opens the home page instead of a blank one.
        if (history != null && history.size > 0 && url != null &&
            (url.startsWith("http://") || url.startsWith("https://"))
        ) {
            webView.loadSiteUrl(url)
            true
        } else {
            false
        }
    } catch (t: Throwable) {
        Log.e(TAG, "WebView state restore failed", t)
        false
    }

    /**
     * Logcat-only: the panel's refresh-rate situation, to tell whether an OEM
     * throttles third-party apps to 60 Hz while Chrome runs at 90/120 Hz.
     */
    @Suppress("DEPRECATION")
    private fun logDisplayModes() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            val display = windowManager.defaultDisplay
            val current = display.mode
            val supported = display.supportedModes.joinToString(" ") {
                String.format(Locale.US, "%dx%d@%.0f", it.physicalWidth, it.physicalHeight, it.refreshRate)
            }
            Log.d(
                TAG,
                String.format(
                    Locale.US, "display: current mode %dx%d@%.0fHz, supported: %s",
                    current.physicalWidth, current.physicalHeight, current.refreshRate, supported
                )
            )
        } catch (t: Throwable) {
            Log.e(TAG, "display mode query failed", t)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (openIncomingLink(intent)) return
        if (openNewChatShortcut(intent)) return
        share.handleShareIntent(intent)
    }

    /**
     * The launcher's New chat shortcut while FlipGPT is already
     * running: start fresh in the main page, in front. Popups and
     * fullscreen close first, as for an incoming link, and the
     * remembered chat is preserved (see preserveLastChatOnHome)
     * so a later ordinary launch still reopens it. Back returns
     * through WebView history to the chat that was left.
     */
    private fun openNewChatShortcut(intent: Intent): Boolean {
        if (!AppShortcut.isNewChat(intent.action)) return false
        val view = webViewOrNull ?: return false
        hideFullscreen()
        while (popups.closeTop()) {
            // Close every popup on screen, newest first.
        }
        preserveLastChatOnHome = true
        view.loadSiteUrl(SiteConfig.HOME_URL)
        view.requestFocus()
        return true
    }

    /**
     * A ChatGPT link tapped in another app while FlipGPT is
     * already running: load it in the main page, in front. Any
     * popup (a half-done sign-in included) and any fullscreen
     * video close first — the user just chose this link over
     * whatever was on screen, and loading behind either would
     * strand it. Back still returns through WebView history.
     */
    private fun openIncomingLink(intent: Intent): Boolean {
        val target = IncomingLink.target(
            intent.action, intent.dataString,
        ) ?: return false
        val view = webViewOrNull ?: return false
        hideFullscreen()
        while (popups.closeTop()) {
            // Close every popup on screen, newest first.
        }
        view.loadSiteUrl(target)
        view.requestFocus()
        return true
    }

    override fun onStop() {
        super.onStop()
        // Leaving the app invalidates a pending shared file so it can never
        // silently hijack a later file-picker invocation.
        share.pendingShareFileUri = null
    }

    /**
     * Wires up the main WebView: the initial instance from the layout, or the
     * fresh one after a renderer crash.
     */
    private fun setupMainWebView() {
        configureWebView(webView.settings)
        applyHideScrollBars()
        webClients.attachTo(webView)
        downloads.attachTo(webView)
        imageActions.attachTo(webView)
        PageScripts.installAtDocumentStart(webView)
    }

    /** Replaces a dead main WebView with a fresh one (renderer crash path). */
    internal fun recreateMainWebView() {
        exitFullscreenIfOwnedBy(webView)
        val dead = webView
        try {
            rootLayout.removeView(dead)
            // destroy() is deferred: this runs inside onRenderProcessGone of the
            // dead WebView, and destroying it from within that callback crashes
            // some Chromium builds (Android 15).
            rootLayout.post {
                try {
                    dead.destroy()
                } catch (t: Throwable) {
                    Log.e(TAG, "deferred main WebView destroy failed", t)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error destroying dead WebView", t)
        }
        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        rootLayout.addView(webView, 0)
        setupMainWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(settings: WebSettings) {
        settings.apply {
            javaScriptEnabled = true
            // Stay signed in across restarts (Joe, Dec 24, 2026): DOM storage
            // and the WebView database hold the provider session alongside
            // cookies. Nothing clears them on launch or update; CacheCleaner
            // only sweeps share/camera files in cacheDir.
            domStorageEnabled = true
            databaseEnabled = true
            // Load page images (menu toggle): off is the data saver
            // for a keypad phone on a slow or metered connection --
            // text arrives without waiting on every picture. On by
            // default so generated images and attachments just show.
            val loadImages = appPrefs.getBoolean(App.PREF_LOAD_IMAGES, true)
            loadsImagesAutomatically = loadImages
            blockNetworkImage = !loadImages

            // Explicit security posture instead of platform defaults, which shift
            // with targetSdk: no local file or content access from the page, Safe
            // Browsing on, and no http:// subresources inside the HTTPS page
            // (chatgpt.com and every auth host are HTTPS-only).
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = true

            // Use saved page copies first (menu toggle): off by
            // default, so pages follow the usual freshness rules.
            // On serves the saved copies of page files even when
            // they are past their freshness date, fetching only
            // what was never saved -- faster and cheaper on a
            // slow or metered connection, at the risk of an old
            // page shell until it is turned off again.
            cacheMode = if (
                appPrefs.getBoolean(App.PREF_SAVED_COPIES_FIRST, false)
            ) {
                WebSettings.LOAD_CACHE_ELSE_NETWORK
            } else {
                WebSettings.LOAD_DEFAULT
            }
            // Page media plays by itself (menu toggle): on by
            // default, as before, so page voice and generated
            // audio just play. Off asks the page to wait for a
            // press before sound or video starts -- no surprise
            // audio, and no data spent on media nobody asked for.
            mediaPlaybackRequiresUserGesture =
                !appPrefs.getBoolean(App.PREF_MEDIA_AUTOPLAY, true)

            // Needed so window.open() from sign-in and share menus reaches onCreateWindow.
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true

            // Desktop site (menu toggle): off by default, so the
            // phone layout the keypad layer is tuned for loads.
            // On asks for the desktop layout instead -- the way
            // in when the phone layout hides a control. Popups
            // copy this from the main page at creation.
            userAgentString = SiteConfig.userAgent(
                appPrefs.getBoolean(App.PREF_DESKTOP_SITE, false)
            )

            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            setSupportZoom(true)
            displayZoomControls = false
            // Pinch zoom needs touch; the menu cycles this instead
            // (see TextZoom), and the choice survives restarts.
            textZoom = TextZoom.sanitize(
                appPrefs.getInt(App.PREF_TEXT_ZOOM, TextZoom.DEFAULT)
            )
        }
        // Whole-page zoom from the menu (see PageZoom): the initial
        // scale carries the remembered level into every page load.
        webView.setInitialScale(
            PageZoom.initialScale(
                PageZoom.sanitize(
                    appPrefs.getInt(App.PREF_PAGE_ZOOM, PageZoom.DEFAULT)
                ),
                resources.displayMetrics.density,
            )
        )

        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.requestFocus()
        applyWebViewBackground(webView)

        // Stay signed in (Joe, Dec 24, 2026): accept cookies explicitly
        // instead of relying on the platform default, and allow third-party
        // cookies on the main view too - the auth chain (auth.openai.com,
        // accounts.google.com) does not always run in a popup, and rejecting
        // its cookies there dropped the session between launches. This is a
        // single-purpose client; session persistence wins over tracker
        // blocking. Cookies flush on page finish, pause, stop and destroy.
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        // chrome://inspect only in experimental builds, never in release.
        if (BuildConfig.EXPERIMENTAL) WebView.setWebContentsDebuggingEnabled(true)

        webView.addJavascriptInterface(WebAppBridge(this, webView), WebAppBridge.NAME)
    }

    /**
     * Solid WebView background matching the theme. The default is opaque white,
     * which flashes on every reload, renderer rebuild and popup navigation
     * before the site's CSS paints. Only that pre-paint flash depends on it.
     */
    internal fun applyWebViewBackground(
        target: WebView,
        dark: Boolean = isDarkMode,
    ) {
        target.setBackgroundColor(
            if (dark) DARK_BACKGROUND else LIGHT_BACKGROUND
        )
    }

    /**
     * Pins the window and root layout to the page background. Without it, the
     * one-frame gap when the GPU surface is recreated on resume shows the
     * theme's pure black colorBackground through the transparent root (the
     * "black flash"). This is the reliable first defense; [ResumeSnapshot] is
     * the stronger mask on top when its PixelCopy finishes in time.
     */
    private fun applyBackgroundColors(dark: Boolean = isDarkMode) {
        val color = if (dark) DARK_BACKGROUND else LIGHT_BACKGROUND
        try {
            window.setBackgroundDrawable(ColorDrawable(color))
        } catch (t: Throwable) {
            Log.e(TAG, "window setBackgroundDrawable threw", t)
        }
        if (::rootLayout.isInitialized) rootLayout.setBackgroundColor(color)
    }

    /**
     * Re-applies the status and navigation bar colors and icon appearance from
     * the current configuration. The theme sets them once at window creation,
     * and uiMode is in configChanges (to keep the WebView and its conversation
     * alive when the system toggles dark mode), so the activity is not recreated
     * and the bars would keep the old mode. Idempotent when the mode did not change.
     */
    @Suppress("DEPRECATION")
    private fun applySystemBarColors() {
        try {
            val barColor = ContextCompat.getColor(this, R.color.status_bar_bg)
            val lightBars = resources.getBoolean(R.bool.window_light_status_bar)
            window.statusBarColor = barColor
            window.navigationBarColor = barColor

            val decor = window.decorView
            var flags = decor.systemUiVisibility
            flags = flags.withFlag(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR, lightBars)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags = flags.withFlag(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR, lightBars)
            }
            decor.systemUiVisibility = flags
        } catch (t: Throwable) {
            Log.e(TAG, "applySystemBarColors failed", t)
        }
    }

    private fun Int.withFlag(flag: Int, enabled: Boolean): Int =
        if (enabled) this or flag else this and flag.inv()

    override fun onPause() {
        super.onPause()
        // Reaching pause proves this launch was real and interactive. A process
        // death while backgrounded is then normal lifecycle (OEM task managers
        // kill background processes aggressively), not a WebView crash, so the
        // crash counter is reset here to stop background kills from adding up
        // to a WebView-picker bounce. A genuine crash loop still trips it,
        // because those launches die in the foreground before the first pause.
        CrashTracker.reset()
        keypad.stopReplyWatch()
        // Pause layout and animation in each view so a streaming
        // chat does not drain the battery in the background.
        // That alone does not stop JavaScript timers — they keep
        // firing process-wide (the page's intervals, and the
        // focus guard's twice-a-second tick) until pauseTimers,
        // which is global, so one view answering covers the
        // popups too (PageTimers pairs it with onResume).
        webViewOrNull?.onPause()
        popups.pauseAll()
        if (pageTimers.pause()) {
            (webViewOrNull ?: popups.topPopup())?.pauseTimers()
        }
        CookieManager.getInstance().flush()
    }

    override fun onResume() {
        super.onResume()
        // Re-read: the Settings switch may have flipped while
        // this screen was behind it.
        applyScreenPrivacy()
        // Restart the JavaScript timers onPause stopped, before
        // the views wake, so the page is live when it repaints.
        // The first resume after launch paused nothing and
        // PageTimers keeps this a no-op then.
        if (pageTimers.resume()) {
            (webViewOrNull ?: popups.topPopup())?.resumeTimers()
        }
        webViewOrNull?.onResume()
        popups.resumeAll()
        keypad.startReplyWatch()
    }

    /**
     * The system asking for memory back (low-memory Go phones do
     * this before killing apps): drop the WebView resource cache
     * held in RAM, which is the large thing that can go without
     * losing the conversation — page, history and draft stay,
     * and the disk cache is kept so refetches stay local. The
     * cache is per-application, so one view answering covers the
     * popups too (MemoryTrim decides which levels are worth it).
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!MemoryTrim.shouldClearRamCache(level)) return
        (webViewOrNull ?: popups.topPopup())?.clearCache(false)
    }

    /** Persists the back/forward list so [restoreWebViewState] can reopen the conversation. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        try {
            webViewOrNull?.saveState(outState)
        } catch (t: Throwable) {
            Log.e(TAG, "WebView saveState failed", t)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            // About to be backgrounded: capture now, while the surface is alive, to mask the resume flash.
            // With screen privacy on no picture of the chat is taken.
            if (ScreenPrivacy.shouldCaptureSnapshot(screenPrivacyEnabled())) {
                resumeSnapshot?.capture()
            }
        } else {
            // Give the WebView time to repaint before the snapshot goes away.
            resumeSnapshot?.scheduleFadeOut(ResumeSnapshot.FADE_OUT_DELAY_MS)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // uiMode is in configChanges, so the activity and WebView survive a dark-mode
        // switch. Everything that was themed at creation is re-applied by hand.
        // The WebViews' own pre-paint backgrounds and the loading
        // overlay were colored once, at creation: without this a
        // flip to dark left a white flash behind every reload and
        // popup, and the loading logo swapped onto the old mode's
        // overlay. Only a genuine night flip needs it (NightFlip);
        // the window and bars below are cheap and stay unconditional.
        val dark = NightFlip.isNight(newConfig.uiMode)
        if (nightFlip.observe(dark)) {
            webViewOrNull?.let { applyWebViewBackground(it, dark) }
            popups.applyBackgroundToAll(dark)
            if (::loadingScreen.isInitialized) {
                loadingScreen.updateThemeColors(dark)
            }
        }
        applyBackgroundColors(dark)
        applySystemBarColors()
    }

    /**
     * The system's keyboard-shortcut helper used to list only the
     * platform defaults, none of FlipGPT's own keys — on a keypad
     * phone those keys are the whole interface, so the helper now
     * names them (see KeyboardShortcuts for the exact list, which
     * is only what the key layer already binds). The helper and
     * its types arrived in API 24; older phones never call this.
     */
    @SuppressLint("NewApi")
    override fun onProvideKeyboardShortcuts(
        data: MutableList<KeyboardShortcutGroup>,
        menu: Menu?,
        deviceId: Int,
    ) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val items = KeyboardShortcuts.entries.map { entry ->
            KeyboardShortcutInfo(
                getString(shortcutLabelRes(entry.kind)),
                entry.keyCode,
                if (entry.shift) KeyEvent.META_SHIFT_ON else 0,
            )
        }
        data.add(KeyboardShortcutGroup(getString(R.string.app_name), items))
    }

    private fun shortcutLabelRes(kind: KeyboardShortcuts.Kind): Int = when (kind) {
        KeyboardShortcuts.Kind.OPEN_MENU -> R.string.shortcut_open_menu
        KeyboardShortcuts.Kind.BACK -> R.string.shortcut_back
        KeyboardShortcuts.Kind.FIND_IN_PAGE -> R.string.keypad_menu_find
        KeyboardShortcuts.Kind.VOICE -> R.string.keypad_menu_voice
        KeyboardShortcuts.Kind.FORWARD -> R.string.keypad_menu_forward
        KeyboardShortcuts.Kind.SCROLL_UP -> R.string.shortcut_scroll_up
        KeyboardShortcuts.Kind.SCROLL_DOWN -> R.string.shortcut_scroll_down
        KeyboardShortcuts.Kind.PREVIOUS_HIGHLIGHT ->
            R.string.shortcut_previous_highlight
        KeyboardShortcuts.Kind.NEXT_HIGHLIGHT -> R.string.shortcut_next_highlight
        KeyboardShortcuts.Kind.ACTIVATE_HIGHLIGHT ->
            R.string.shortcut_activate_highlight
        KeyboardShortcuts.Kind.PAGE_UP -> R.string.shortcut_page_up
        KeyboardShortcuts.Kind.PAGE_DOWN -> R.string.shortcut_page_down
        KeyboardShortcuts.Kind.JUMP_TO_TOP -> R.string.keypad_menu_top
        KeyboardShortcuts.Kind.JUMP_TO_LATEST -> R.string.keypad_menu_latest
        KeyboardShortcuts.Kind.NEXT_HIGHLIGHT_TAB ->
            R.string.shortcut_next_highlight
        KeyboardShortcuts.Kind.PREVIOUS_HIGHLIGHT_TAB ->
            R.string.shortcut_previous_highlight
    }

    /** D-pad/softkeys first; everything else (typing) falls through. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (fullscreenView != null) {
            // Fullscreen sits above the page: the key layer must not
            // scroll, step or open the menu on the page behind the
            // video. Back keys leave fullscreen; volume still works;
            // everything else is consumed until fullscreen ends.
            return when (event.keyCode) {
                KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_ENDCALL, KeyEvent.KEYCODE_ESCAPE -> {
                    if (event.action == KeyEvent.ACTION_DOWN &&
                        event.repeatCount == 0
                    ) {
                        handleBackKey()
                    }
                    true
                }
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE -> super.dispatchKeyEvent(event)
                else -> true
            }
        }
        if (::webView.isInitialized && keypad.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /**
     * Shows a page fullscreen view (a video's fullscreen button).
     * Neither chrome client handled this before, so the request
     * silently did nothing and the video stayed page-sized.
     */
    internal fun showFullscreen(
        owner: WebView,
        view: View,
        callback: WebChromeClient.CustomViewCallback,
    ) {
        if (fullscreenView != null) {
            // One fullscreen at a time; refusing tells the page so
            // it does not wait on a view that will never show.
            try {
                callback.onCustomViewHidden()
            } catch (t: Throwable) {
                Log.e(TAG, "fullscreen refusal callback failed", t)
            }
            return
        }
        (view.parent as? ViewGroup)?.removeView(view)
        view.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        view.setBackgroundColor(0xFF000000.toInt())
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        fullscreenView = view
        fullscreenCallback = callback
        fullscreenOwner = owner
        rootLayout.addView(view)
        view.requestFocus()
        val decor = window.decorView
        savedSystemUiVisibility = decor.systemUiVisibility
        @Suppress("DEPRECATION")
        decor.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        applyKeepScreenOn()
        longToast(getString(R.string.fullscreen_hint))
    }

    /** The page left fullscreen itself, or Back asked to leave. */
    internal fun hideFullscreen() {
        val view = fullscreenView ?: return
        val callback = fullscreenCallback
        val owner = fullscreenOwner
        // Clear first: telling the page can call straight back
        // into onHideCustomView, which must find nothing to redo.
        fullscreenView = null
        fullscreenCallback = null
        fullscreenOwner = null
        try {
            rootLayout.removeView(view)
        } catch (t: Throwable) {
            Log.e(TAG, "fullscreen view removal failed", t)
        }
        savedSystemUiVisibility?.let { window.decorView.systemUiVisibility = it }
        savedSystemUiVisibility = null
        applySystemBarColors()
        applyKeepScreenOn()
        (popups.topPopup() ?: owner?.takeIf { it.parent != null }
            ?: webViewOrNull)?.requestFocus()
        try {
            callback?.onCustomViewHidden()
        } catch (t: Throwable) {
            Log.e(TAG, "fullscreen hidden callback failed", t)
        }
    }

    /** A WebView going away must not strand its fullscreen view. */
    internal fun exitFullscreenIfOwnedBy(owner: WebView) {
        if (fullscreenOwner === owner) hideFullscreen()
    }


    /** RIGHT softkey / Back: close popup, else WebView history, else exit. */
    internal fun handleBackKey() {
        when (KeyRouting.backAction(
            isEditing = false,
            hasOpenPopup = popups.hasOpenPopup(),
            canGoBack = webViewOrNull?.canGoBack() == true,
            hasFullscreen = fullscreenView != null,
        )) {
            KeyRouting.BackAction.EXIT_FULLSCREEN -> hideFullscreen()
            KeyRouting.BackAction.CLOSE_POPUP -> popups.closeTop()
            KeyRouting.BackAction.GO_BACK -> webView.goBack()
            KeyRouting.BackAction.EXIT -> finish()
            // Menu close, typing pause and the unsent-draft confirm are
            // decided in KeypadLayer (which reads the page state) before
            // this is called; "leave anyway" lands back here to proceed.
            KeyRouting.BackAction.CLOSE_MENU -> Unit
            KeyRouting.BackAction.PAUSE_TYPING -> Unit
            KeyRouting.BackAction.CONFIRM_LEAVE_DRAFT -> Unit
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() = handleBackKey()

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!fileChooser.onActivityResult(requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        fileChooser.onRequestPermissionsResult(requestCode, grantResults)
        webPermissions.onRequestPermissionsResult(requestCode)
        downloads.onRequestPermissionsResult(requestCode, grantResults)
    }

    override fun onDestroy() {
        // Last chance to persist session cookies before teardown.
        CookieManager.getInstance().flush()
        // A clean destroy is not a crash. Resetting here stops abandoned launches
        // (swipe-away) from counting toward the "pick another WebView" bounce.
        CrashTracker.reset()
        hideFullscreen()
        popups.destroyAll()
        webClients.dismissOfflineDialog()
        // Not initialized when onCreate bailed out early (share relay, pre-launch checks).
        if (::loadingScreen.isInitialized) loadingScreen.stopLogoAnimation()
        if (::webView.isInitialized) {
            // Documented teardown order: detach, remove child views, destroy.
            try {
                rootLayout.removeView(webView)
                webView.removeAllViews()
                webView.destroy()
            } catch (e: Exception) {
                Log.e(TAG, "Error destroying WebView", e)
            }
        }
        fileChooser.release()
        webPermissions.release()
        downloads.release()
        imageActions.release()
        keypad.shutdown()
        share.release()
        super.onDestroy()
    }

    private companion object {
        const val TAG = SiteConfig.LOG_TAG
        const val SPLASH_FADE_MS = 300L

        // ChatGPT's own surface colors (see SiteConfig for the other site specifics).
        const val DARK_BACKGROUND = 0xFF0D0D0D.toInt()
        const val LIGHT_BACKGROUND = 0xFFFFFFFF.toInt()
    }
}
