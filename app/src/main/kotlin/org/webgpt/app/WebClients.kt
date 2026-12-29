package org.webgpt.app

import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Message
import android.util.Log
import android.webkit.ClientCertRequest
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.webgpt.app.webview.CrashTracker
import kotlin.concurrent.thread

/**
 * The WebChromeClient and WebViewClient of the main WebView. Popup WebViews get
 * their own clients from [PopupManager]; this class only serves the main one.
 */
internal class WebClients(private val activity: MainActivity) {

    private var offlineDialog: AlertDialog? = null

    /**
     * The last page of the site (not a sign-in page) the main WebView showed, kept so a
     * dead renderer can reopen the chat the user had instead of the home page. Written
     * on the UI thread only.
     */
    private var lastSiteUrl: String? = null

    /** True from a recovery reload until a page finishes, so a page that keeps killing the renderer cannot loop. */
    private var recoveryReloadPending = false

    /**
     * The Recents label last handed to the system, so a page
     * re-reporting the same title (the single-page app does,
     * often) does not keep re-setting it. Written on the UI
     * thread only, like [lastSiteUrl].
     */
    private var lastTaskLabel: String? = null

    /**
     * The site icon shown beside that label in Recents (see
     * [TaskIcon]), already scaled to its cap, and the tracker
     * deciding when a newly reported icon replaces or clears
     * it. UI thread only, like [lastTaskLabel].
     */
    private var taskIcon: Bitmap? = null
    private val taskIconTracker = TaskIcon.Tracker()

    /**
     * The touch-icon address last fetched (or being fetched)
     * and the page host that named it, so the same address is
     * not fetched on every navigation and a result landing
     * after the page moved to another host is dropped (see
     * [TouchIcon]). [touchIconRequest] counts fetches: only
     * the newest one's result may land. UI thread only.
     */
    private var lastTouchIconAttempt: String? = null
    private var lastTouchIconPageHost: String? = null
    private var touchIconRequest = 0

    /**
     * Names the task after the chat on screen (see [TaskLabel]),
     * so Recents tells chats apart instead of showing the app
     * name alone. Main page only: this client never serves a
     * popup, so a sign-in page cannot rename the task.
     */
    private fun showTaskLabel(pageTitle: String?) {
        val label = TaskLabel.labelFor(
            pageTitle,
            activity.getString(R.string.app_name),
        )
        if (label == lastTaskLabel) return
        lastTaskLabel = label
        applyTaskDescription()
    }

    /**
     * Shows the main site's own icon beside the chat's name in
     * Recents, so the task is recognisable at a glance while
     * stepping through Recents on the keypad. The page-supplied
     * icon is bounded and scaled by [TaskIcon] first; a repeat
     * from the host already shown changes nothing, and moving
     * to a host with no usable icon clears the old site's.
     */
    private fun showTaskIcon(view: WebView, icon: Bitmap?) {
        val host = runCatching { Uri.parse(view.url).host }.getOrNull()
        val decision = taskIconTracker.decide(
            host,
            icon?.width ?: 0,
            icon?.height ?: 0,
        )
        when (decision) {
            TaskIcon.Decision.KEEP -> Unit
            TaskIcon.Decision.CLEAR -> {
                taskIcon = null
                forgetTouchIconAttempt()
                applyTaskDescription()
            }
            TaskIcon.Decision.REPLACE -> {
                // decide() only answers REPLACE for a usable
                // icon, so it is present and in bounds here.
                val source = icon ?: return
                if (source.isRecycled) return
                // A different host's favicon replacing the
                // icon means any touch-icon attempt belongs
                // to the site that was left.
                if (!TouchIcon.sameHost(host, lastTouchIconPageHost)) {
                    forgetTouchIconAttempt()
                }
                replaceTaskIcon(source)
            }
        }
    }

    /** Scales [source] to the Recents cap and shows it. */
    private fun replaceTaskIcon(source: Bitmap) {
        val (w, h) = TaskIcon.scaledSize(source.width, source.height)
        taskIcon = if (w == source.width && h == source.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, w, h, true)
        }
        applyTaskDescription()
    }

    /**
     * Drops the remembered touch-icon attempt and invalidates
     * any fetch still in flight, so returning to a site (or
     * arriving at one naming the same icon address) fetches
     * afresh instead of being refused as a repeat.
     */
    private fun forgetTouchIconAttempt() {
        lastTouchIconAttempt = null
        lastTouchIconPageHost = null
        touchIconRequest++
    }

    private fun taskIconLongSide(): Int {
        val icon = taskIcon ?: return 0
        return maxOf(icon.width, icon.height)
    }

    /**
     * Fetches the touch icon the main page named (see
     * [TouchIcon]) and shows it in Recents if it beats the
     * favicon already there. The address is page-supplied:
     * https only, no cookies or Referer, redirects may not
     * downgrade, the answer is byte-capped and its size is
     * checked from the image header before any full decode.
     * A result landing after the page moved host, after a
     * newer fetch started, or after the activity went away
     * is dropped.
     */
    private fun fetchTouchIcon(view: WebView, url: String?) {
        val address = url?.trim().orEmpty()
        if (!TouchIcon.shouldFetch(
                address,
                lastTouchIconAttempt,
                taskIconLongSide(),
            )
        ) {
            return
        }
        val pageHost = runCatching { Uri.parse(view.url).host }
            .getOrNull()
        lastTouchIconAttempt = address
        lastTouchIconPageHost = pageHost
        val request = ++touchIconRequest
        thread(name = "touch-icon") {
            val fetched = runCatching { downloadTouchIcon(address) }
                .getOrNull()
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) {
                    return@runOnUiThread
                }
                if (request != touchIconRequest) return@runOnUiThread
                val currentHost = runCatching {
                    Uri.parse(view.url).host
                }.getOrNull()
                if (!TouchIcon.sameHost(pageHost, currentHost)) {
                    return@runOnUiThread
                }
                val icon = fetched ?: return@runOnUiThread
                if (icon.isRecycled) return@runOnUiThread
                if (!TouchIcon.isImprovement(
                        icon.width,
                        icon.height,
                        taskIconLongSide(),
                    )
                ) {
                    return@runOnUiThread
                }
                // Shown through this route, not decide(): the
                // tracker must still know, or the favicon
                // reported next would replace the larger icon
                // with the smaller one.
                taskIconTracker.noteReplaced(pageHost)
                replaceTaskIcon(icon)
            }
        }
    }

    /** Downloads and decodes one touch icon, or null. Worker thread only. */
    private fun downloadTouchIcon(address: String): Bitmap? {
        val connection = RedirectFetch.open(address, httpsOnly = true) {
                conn, _ ->
            conn.connectTimeout = TOUCH_ICON_TIMEOUT_MS
            conn.readTimeout = TOUCH_ICON_TIMEOUT_MS
            conn.setRequestProperty("Accept", "image/*")
        }
        try {
            if (connection.responseCode != 200) return null
            val contentType = connection.contentType
                ?.substringBefore(';')?.trim()?.lowercase()
            if (contentType != null &&
                !contentType.startsWith("image/")
            ) {
                return null
            }
            if (connection.contentLength > TouchIcon.MAX_BYTES) {
                return null
            }
            val bytes = connection.inputStream.use { input ->
                val buffer = ByteArray(TouchIcon.MAX_BYTES + 1)
                var total = 0
                while (total < buffer.size) {
                    val read = input.read(
                        buffer,
                        total,
                        buffer.size - total,
                    )
                    if (read < 0) break
                    total += read
                }
                if (total > TouchIcon.MAX_BYTES) return null
                buffer.copyOf(total)
            }
            // Size from the header first: a huge image is
            // refused before it is ever decoded whole.
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (!TaskIcon.isUsable(bounds.outWidth, bounds.outHeight)) {
                return null
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Hands the current label and icon to the system together:
     * setting one without the other would drop whichever was
     * not mentioned, so every change goes through here.
     */
    private fun applyTaskDescription() {
        val label = lastTaskLabel
            ?: activity.getString(R.string.app_name)
                .also { lastTaskLabel = it }
        // The API 33 Builder only accepts an icon resource id,
        // never a Bitmap, so a page-supplied icon can only go
        // through the older constructor (deprecated, still
        // functional). Label-only updates use the Builder where
        // it exists.
        val icon = taskIcon
        val description = when {
            icon != null -> {
                @Suppress("DEPRECATION")
                ActivityManager.TaskDescription(label, icon)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                ActivityManager.TaskDescription.Builder()
                    .setLabel(label)
                    .build()
            else -> {
                @Suppress("DEPRECATION")
                ActivityManager.TaskDescription(label, null as Bitmap?)
            }
        }
        activity.setTaskDescription(description)
    }

    private fun rememberSiteUrl(url: String?) {
        if (url != null && NavigationPolicy.isLoginFinishedUrl(url)) lastSiteUrl = url
        // Persist the chat on screen so a fresh launch reopens it
        // (see LastChat). Only written when it actually changes:
        // history updates fire for every SPA navigation. The
        // Settings switch off means nothing is stored at all.
        val prefs = activity.appPrefs
        if (!prefs.getBoolean(App.PREF_REOPEN_LAST_CHAT, true)) return
        if (activity.preserveLastChatOnHome && LastChat.isHome(url)) {
            activity.preserveLastChatOnHome = false
            return
        }
        val stored = prefs.getString(App.PREF_LAST_CHAT, null)
        val updated = LastChat.update(stored, url)
        if (updated != stored) {
            prefs.edit().apply {
                if (updated == null) remove(App.PREF_LAST_CHAT)
                else putString(App.PREF_LAST_CHAT, updated)
            }.apply()
        }
    }

    /** Dismisses the offline dialog if it is up (the activity is being destroyed). */
    fun dismissOfflineDialog() {
        offlineDialog?.dismiss()
        offlineDialog = null
        SslDialogs.dismiss()
        SafeBrowsingDialogs.dismiss()
        FormResubmitDialogs.dismiss()
    }

    /** Installs both clients on [webView] (the initial instance or the one rebuilt after a renderer crash). */
    fun attachTo(webView: WebView) {
        webView.webChromeClient = chromeClient()
        webView.webViewClient = viewClient()
    }

    private fun chromeClient() = object : WebChromeClient() {

        override fun onConsoleMessage(cm: ConsoleMessage): Boolean {
            // The site's console can contain chat fragments, so release builds
            // must not mirror it into logcat.
            if (BuildConfig.EXPERIMENTAL) {
                Log.d(TAG, "${cm.message()} -- line ${cm.lineNumber()} of ${cm.sourceId()}")
            }
            return true
        }

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            activity.loadingScreen.onPageProgress(newProgress.coerceIn(0, 100))
        }

        // The page title is the chat's name; without this the
        // task in Recents is always just "FlipGPT" and chats
        // cannot be told apart there (TaskLabel tidies it).
        override fun onReceivedTitle(view: WebView, title: String?) {
            showTaskLabel(title)
        }

        // The site's icon beside that name in Recents; without
        // this the task always wears the app icon (TaskIcon
        // bounds the page-supplied bitmap first).
        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            showTaskIcon(view, icon)
        }

        // The page's larger touch icon, named by address
        // only; fetched and shown in Recents when it beats
        // the favicon (TouchIcon). Main page only, like the
        // favicon above: a sign-in popup must not rebrand
        // the task.
        override fun onReceivedTouchIconUrl(
            view: WebView,
            url: String?,
            precomposed: Boolean,
        ) {
            fetchTouchIcon(view, url)
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            activity.webPermissions.handle(request)
        }

        // The page withdrew its camera/microphone request: it
        // must leave the queue instead of being answered later
        // as if still wanted (WebPermissions.onCanceled).
        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            activity.webPermissions.onCanceled(request)
        }

        // Location is never shared (no permission held); the page
        // is told no at once and the user is told it asked
        // (GeolocationDenial), instead of the silent default.
        override fun onGeolocationPermissionsShowPrompt(
            origin: String?,
            callback: GeolocationPermissions.Callback?,
        ) {
            GeolocationDenial.handle(activity, origin, callback)
        }

        // Page dialogs FlipGPT's way: right softkey backs out, safe
        // button first, prompt box typeable on a keypad (JsDialogs).
        override fun onJsAlert(
            view: WebView, url: String?, message: String?, result: JsResult,
        ): Boolean = JsDialogs.alert(activity, url, message, result)

        override fun onJsConfirm(
            view: WebView, url: String?, message: String?, result: JsResult,
        ): Boolean = JsDialogs.confirm(activity, url, message, result)

        override fun onJsPrompt(
            view: WebView, url: String?, message: String?,
            defaultValue: String?, result: JsPromptResult,
        ): Boolean = JsDialogs.prompt(activity, url, message, defaultValue, result)

        override fun onJsBeforeUnload(
            view: WebView, url: String?, message: String?, result: JsResult,
        ): Boolean = JsDialogs.beforeUnload(activity, url, message, result)

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean = activity.fileChooser.open(webView, filePathCallback, fileChooserParams)

        // Page fullscreen (video): without these the request did
        // nothing at all. MainActivity owns the view, the system
        // bars and the Back key that leaves it.
        override fun onShowCustomView(
            view: android.view.View,
            callback: CustomViewCallback,
        ) {
            activity.showFullscreen(activity.webView, view, callback)
        }

        override fun onHideCustomView() {
            activity.hideFullscreen()
        }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message,
        ): Boolean {
            // Routing happens in the popup's own shouldOverrideUrlLoading:
            // internal pages load in the popup, external hosts go to the browser.
            return activity.popups.create(resultMsg)
        }

        // A page asking to close the main window used to meet
        // the platform default, which does nothing, so a page
        // that thought it had closed just sat there. The window
        // stays open — leaving is the user's call — and the
        // user is told it asked (CloseWindowNotice). A popup
        // asking to close itself is closed in PopupManager.
        override fun onCloseWindow(window: WebView?) {
            CloseWindowNotice.handle(activity, window?.url)
        }

        // A page asking for focus (window.focus()) used to meet
        // the platform default, which does nothing — on a keypad
        // that can leave the keys going nowhere. The main page
        // takes focus only while it is the window on screen:
        // behind a sign-in popup it must not pull the keys away
        // from the popup (PageFocusGate).
        override fun onRequestFocus(view: WebView) {
            if (
                PageFocusGate.mayTakeFocus(
                    isWindowOnScreen = !activity.popups.hasOpenPopup(),
                    isAttached = view.parent != null,
                    activityGone = activity.isFinishing || activity.isDestroyed,
                    fullscreenUp = activity.isFullscreenUp,
                )
            ) {
                view.requestFocus()
            }
        }
    }

    private fun viewClient() = object : WebViewClient() {

        @Deprecated("Legacy callback for API < 24")
        @Suppress("OVERRIDE_DEPRECATION")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
            // Legacy callback (fires for all frames): URLs without a host
            // (blob:, data:) must load, or iframe apps break.
            return NavigationPolicy.decideFrame(url).apply(activity, url)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !request.isForMainFrame) {
                return NavigationPolicy.decideFrame(url).apply(activity, url)
            }
            val signInContext = NavigationPolicy.isSignInContextUrl(view.url)
            return NavigationPolicy.decideMainFrame(url, signInContext).apply(activity, url)
        }

        // A server asking for a username and password (401) used
        // to be cancelled silently by the platform default, leaving
        // a bare error page. HttpAuthDialogs asks FlipGPT's way.
        override fun onReceivedHttpAuthRequest(
            view: WebView,
            handler: HttpAuthHandler?,
            host: String?,
            realm: String?,
        ) {
            HttpAuthDialogs.handle(activity, handler, host, realm)
        }

        // A server asking for a client certificate used to be
        // cancelled silently by the platform default, so the page
        // simply failed. No certificate is sent, and the user is
        // told it asked (ClientCertDenial).
        override fun onReceivedClientCertRequest(
            view: WebView,
            request: ClientCertRequest?,
        ) {
            ClientCertDenial.handle(activity, request)
        }

        // A page asking FlipGPT to sign the user in automatically
        // with an account on the phone used to meet the platform
        // default, which does nothing, so sign-in just sat there.
        // No account is used, and the user is told it asked
        // (LoginRequestNotice). The account and arguments the page
        // supplied are deliberately not passed on.
        override fun onReceivedLoginRequest(
            view: WebView,
            realm: String?,
            account: String?,
            args: String?,
        ) {
            LoginRequestNotice.handle(activity, view.url, realm)
        }

        // A page bouncing itself between addresses used to be
        // cancelled silently by the platform default, so it simply
        // never arrived. The load stops and the user is told which
        // site looped (RedirectLoopNotice); the loading overlay
        // comes down too, since a cancelled first load may never
        // finish to hide it.
        override fun onTooManyRedirects(
            view: WebView?,
            cancelMsg: Message?,
            continueMsg: Message?,
        ) {
            RedirectLoopNotice.handle(activity, view?.url, cancelMsg) {
                val loadingScreen = activity.loadingScreen
                loadingScreen.overlay.visibility = android.view.View.GONE
                loadingScreen.stopLogoAnimation()
            }
        }

        // A load the site itself answered with an HTTP error
        // (404, 403, 500...) used to render the server's bare
        // error page with nothing said. Explained by toast, page
        // left as sent (HttpErrorNotice); main frame only, so API
        // failures never toast over a working chat.
        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse,
        ) {
            HttpErrorNotice.handle(activity, request, errorResponse)
        }

        @Deprecated("Legacy callback for API < 23")
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onReceivedError(
            view: WebView,
            errorCode: Int,
            description: String?,
            failingUrl: String?,
        ) {
            // The legacy callback fires for the main frame only.
            // Only failures a retry could fix are explained as a
            // connection problem (see LoadErrors).
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M &&
                LoadErrors.shouldExplain(errorCode, isForMainFrame = true)
            ) {
                showOfflineDialog(failingUrl)
            }
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError,
        ) {
            // Main frame only, so a failed subresource of the SPA does not raise the
            // dialog, and only failures a retry could fix are explained as a
            // connection problem (see LoadErrors): a redirect to an address the
            // WebView cannot open, or a certificate failure the certificate dialog
            // already explains, must not also raise this one.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                LoadErrors.shouldExplain(error.errorCode, request.isForMainFrame)
            ) {
                showOfflineDialog(request.url?.toString())
            }
        }

        override fun onReceivedSslError(
            view: WebView,
            handler: SslErrorHandler?,
            error: SslError?,
        ) {
            // Cancelled always, explained when it is the site or the
            // sign-in chain (SslDialogs): the default left a blank
            // page with no hint the clock or the network was at fault.
            // Retry returns to the chat that failed, like the offline
            // dialog, never replaying a sign-in address.
            val retryTarget = OfflineRetry.target(error?.url, lastSiteUrl)
            SslDialogs.handle(
                activity, handler, error,
                closeLabelRes = R.string.offline_close,
                onShow = {
                    val loadingScreen = activity.loadingScreen
                    loadingScreen.overlay.visibility = android.view.View.GONE
                    loadingScreen.stopLogoAnimation()
                },
                onRetry = {
                    activity.initialLoadComplete = false
                    val loadingScreen = activity.loadingScreen
                    loadingScreen.overlay.visibility = android.view.View.VISIBLE
                    loadingScreen.startLogoAnimation()
                    loadingScreen.syncProgressBar()
                    activity.webView.loadSiteUrl(retryTarget)
                },
                onClose = { activity.finishAffinity() },
            )
        }

        override fun onSafeBrowsingHit(
            view: WebView,
            request: WebResourceRequest,
            threatType: Int,
            callback: SafeBrowsingResponse,
        ) {
            // Turned back always, explained when it is the page
            // itself (SafeBrowsingDialogs): the default bounced a
            // flagged link with nothing said, which on a keypad
            // reads as the link doing nothing.
            SafeBrowsingDialogs.handle(
                activity, request, threatType, callback,
                onShow = {
                    val loadingScreen = activity.loadingScreen
                    loadingScreen.overlay.visibility = android.view.View.GONE
                    loadingScreen.stopLogoAnimation()
                },
            )
        }

        // Going Back or Forward to a form's result page used to
        // be cancelled silently by the platform default, so the
        // page never loaded and nothing said why. Asked instead,
        // with Don't send highlighted (FormResubmitDialogs).
        override fun onFormResubmission(
            view: WebView,
            dontResend: Message?,
            resend: Message?,
        ) {
            FormResubmitDialogs.handle(activity, view.url, dontResend, resend)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            val isMain = view === activity.webViewOrNull
            val reason = if (detail?.didCrash() == true) "CRASH" else "OOM_KILL"
            Log.e(TAG, "WebView renderer gone; recreating WebView (main=$isMain, reason=$reason)")
            if (isMain) {
                activity.initialLoadComplete = false
                // The overlay is not shown here. onPageStarted shows it after
                // 200 ms, so a reload from cache never flashes the loading screen.
                activity.recreateMainWebView()
                // Reopen the chat that was showing. If the recovery reload itself lost the
                // renderer before finishing, the page is the likely cause: go home instead.
                val target = lastSiteUrl.takeUnless { recoveryReloadPending } ?: SiteConfig.HOME_URL
                if (target == SiteConfig.HOME_URL) lastSiteUrl = null
                recoveryReloadPending = target != SiteConfig.HOME_URL
                activity.webView.loadSiteUrl(target)
            }
            // Popups have their own client in PopupManager.
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            rememberSiteUrl(url)
            // Only the initial load shows the overlay. SPA navigations fire
            // onPageStarted too and must not bring it back.
            val loadingScreen = activity.loadingScreen
            if (activity.initialLoadComplete || loadingScreen.overlay.visibility == android.view.View.VISIBLE) return
            // Delayed by 200 ms: a page that loads from cache within that
            // window never shows the loading screen.
            activity.webView.postDelayed({
                if (!activity.initialLoadComplete &&
                    loadingScreen.overlay.visibility != android.view.View.VISIBLE
                ) {
                    loadingScreen.overlay.visibility = android.view.View.VISIBLE
                    loadingScreen.updateLogoForTheme()
                    loadingScreen.startLogoAnimation()
                    loadingScreen.syncProgressBar()
                }
            }, OVERLAY_SHOW_DELAY_MS)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            // The chat URL changes by history.pushState, which fires this and not onPageStarted.
            rememberSiteUrl(url)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            super.onPageFinished(view, url)
            recoveryReloadPending = false
            if (activity.clearHistoryWhenSignOutPageFinishes &&
                !url.isNullOrEmpty() && url != "about:blank"
            ) {
                activity.clearHistoryWhenSignOutPageFinishes = false
                lastSiteUrl = null
                view.clearHistory()
            }
            // A finished load marks this launch as non-crashing.
            CrashTracker.reset()
            CookieManager.getInstance().flush()
            injectAllOverrides(view)
            GoogleSignInGuard.check(activity, view, url)
            activity.share.kickPendingSharePipelines()
            if (activity.initialLoadComplete) return
            // Fallback only. The primary signal is the DOM-ready watcher
            // (WebAppBridge.pageReady). This timer keeps the overlay from
            // getting stuck if the watcher never ran.
            activity.webView.postDelayed({
                if (!activity.initialLoadComplete) activity.loadingScreen.hideNow()
            }, OVERLAY_FALLBACK_HIDE_MS)
        }
    }

    /** onPageFinished fallback, and re-injection after SPA navigations. */
    private fun injectAllOverrides(view: WebView) {
        view.evaluateJavascript(PageScripts.pageOverrides(activity), null)
        // Fallback for WebViews without document-start script support.
        // Main WebView only: the watcher must never run in OAuth or share popups.
        if (view === activity.webViewOrNull) {
            view.evaluateJavascript(PageScripts.pageReadyWatcher(activity), null)
        }
    }

    /**
     * Offline dialog with retry, shown for main-frame load failures.
     * Retry returns to the chat that failed (see [OfflineRetry]),
     * never to a sign-in address and never just to the home page
     * while a chat was opening.
     */
    private fun showOfflineDialog(failingUrl: String?) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed || offlineDialog != null) return@runOnUiThread
            val loadingScreen = activity.loadingScreen
            loadingScreen.overlay.visibility = android.view.View.GONE
            // The overlay is hidden, so its infinite animators would only tick under the dialog.
            loadingScreen.stopLogoAnimation()
            val retryTarget = OfflineRetry.target(failingUrl, lastSiteUrl)
            offlineDialog = MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.offline_title)
                .setMessage(
                    activity.getString(
                        if (retryTarget == SiteConfig.HOME_URL) {
                            R.string.offline_body_home
                        } else {
                            R.string.offline_body_chat
                        },
                        SiteConfig.HOME_HOST,
                    )
                )
                .setCancelable(false)
                .setPositiveButton(R.string.offline_retry) { _, _ ->
                    offlineDialog = null
                    activity.initialLoadComplete = false
                    // The overlay was hidden while the dialog was up: restart
                    // the logo animation and re-sync the progress bar.
                    loadingScreen.overlay.visibility = android.view.View.VISIBLE
                    loadingScreen.startLogoAnimation()
                    loadingScreen.syncProgressBar()
                    activity.webView.loadSiteUrl(retryTarget)
                }
                .setNegativeButton(R.string.offline_close) { _, _ ->
                    offlineDialog = null
                    activity.finishAffinity()
                }
                .show()
            // Non-cancelable: RIGHT softkey is consumed, not a dismissal
            // (dismissing here would strand offlineDialog non-null and
            // block every later offline dialog), and Retry starts
            // focused so Center works with no touch.
            offlineDialog?.rightSoftkeyIsBack(cancelable = false)
            offlineDialog?.focusPositiveButton()
        }
    }

    private companion object {
        const val TAG = SiteConfig.LOG_TAG
        const val OVERLAY_SHOW_DELAY_MS = 200L
        const val OVERLAY_FALLBACK_HIDE_MS = 3_500L
        const val TOUCH_ICON_TIMEOUT_MS = 10_000
    }
}
