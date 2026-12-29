package org.webgpt.app

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Message
import android.util.Log
import android.view.ViewGroup
import android.webkit.ClientCertRequest
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale

/**
 * Owns the extra WebViews the site opens with window.open(): the Google / OpenAI
 * sign-in chain, the share and export menus, and links that turn out to belong
 * in the system browser.
 *
 * A popup is created detached and attached to the layout only when it is known
 * to render something in-app. Attaching it at creation time flashed a fullscreen
 * frame between the tap and the browser opening for every external link.
 */
internal class PopupManager(private val activity: MainActivity) {

    private val views = mutableListOf<WebView>()

    /** The load-error dialog currently up, and the popup it belongs to. */
    private var loadErrorDialog: AlertDialog? = null
    private var loadErrorPopup: WebView? = null

    /** Per-popup sign-in progress. */
    private class PopupState {
        /** True once the popup has been on the sign-in chain and the main WebView still needs a refresh. */
        var loginChain = false
    }

    /**
     * Builds the popup WebView for [resultMsg] (from onCreateWindow) and hands it to the
     * WebView transport. Returns the value for onCreateWindow.
     */
    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    fun create(resultMsg: Message): Boolean {
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        val mainView = activity.webViewOrNull ?: return false
        // Each popup is a whole extra WebView on a Go-edition phone,
        // and a popup can open another, so the count is capped
        // (PopupLimit). Refusing returns false, which is how
        // onCreateWindow says no window was made; the page sees
        // window.open() come back empty instead of the phone
        // quietly filling with WebViews. The toast says why, since
        // a sign-in that needed the slot would otherwise just fail.
        if (!PopupLimit.canOpen(views.size)) {
            Log.w(TAG, "popup refused: ${views.size} already open")
            activity.longToast(activity.getString(R.string.popup_too_many))
            return false
        }

        val popup = WebView(activity)
        // Focusable so the popup, not the main page behind it, holds
        // Android focus (and therefore key/IME delivery) while on screen.
        popup.isFocusable = true
        popup.isFocusableInTouchMode = true
        popup.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        // Pages repaint over this right away. It only removes the white flash in dark mode.
        activity.applyWebViewBackground(popup)

        popup.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            userAgentString = mainView.settings.userAgentString
            textZoom = mainView.settings.textZoom
            // Same Load page images choice as the main page, so a
            // sign-in popup does not quietly fetch what the menu
            // turned off.
            loadsImagesAutomatically = mainView.settings.loadsImagesAutomatically
            blockNetworkImage = mainView.settings.blockNetworkImage
            // Same Page media choice as the main page, so a popup
            // cannot start sound the menu turned off.
            mediaPlaybackRequiresUserGesture =
                mainView.settings.mediaPlaybackRequiresUserGesture
            builtInZoomControls = true
            setSupportZoom(true)
            displayZoomControls = false
            // Same Use saved page copies choice as the main page,
            // so a popup does not quietly fetch fresh copies the
            // menu asked to save data on.
            cacheMode = mainView.settings.cacheMode
            allowFileAccess = false
            allowContentAccess = false
            // Same explicit security posture as the main page
            // instead of platform defaults, which shift with
            // targetSdk: Safe Browsing on, and no http://
            // subresources inside the HTTPS sign-in chain.
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
            // Same viewport handling as the main page, so a
            // sign-in popup lays out for the phone width and
            // opens fitted to the screen instead of at a
            // desktop width the keypad then has to pan across.
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        // Same Hide page scroll bars choice as the main page.
        popup.isVerticalScrollBarEnabled =
            mainView.isVerticalScrollBarEnabled
        popup.isHorizontalScrollBarEnabled =
            mainView.isHorizontalScrollBarEnabled
        // Same remembered whole-page zoom as the main page.
        popup.setInitialScale(
            PageZoom.initialScale(
                PageZoom.sanitize(
                    activity.appPrefs.getInt(App.PREF_PAGE_ZOOM, PageZoom.DEFAULT)
                ),
                activity.resources.displayMetrics.density,
            )
        )

        // Third-party cookies stay enabled here: the accounts.google.com / auth.openai.com
        // redirect chain needs them.
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(popup, true)
        }

        // Kept so the bridge's trust can be revoked when the popup lands on a foreign origin.
        val bridge = WebAppBridge(activity, popup)
        popup.addJavascriptInterface(bridge, "AndroidBridge")

        // Same document-start overrides as the main WebView: popup frames (sign-in,
        // share menus) need the blob and share hooks too. The ready watcher stays
        // out of popups.
        PageScripts.installAtDocumentStart(popup, mainWindow = false)

        val state = PopupState()
        popup.webViewClient = popupWebViewClient(popup, bridge, state)
        popup.webChromeClient = popupChromeClient(popup, state)

        // Same download handling as the main page: an export or
        // attachment download started inside a popup (the share
        // menu's window, a sign-in page's file) had no listener at
        // all, so it silently went nowhere.
        activity.downloads.attachTo(popup)

        views.add(popup)
        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }

    /**
     * Closes the newest popup that is on screen. Returns false if there is none.
     * A popup that has not been attached yet (or never will be) is invisible, so Back
     * must not spend a press on it.
     */
    /** True while a popup (e.g. the sign-in chain) is on screen. */
    fun hasOpenPopup(): Boolean = topPopup() != null

    /** The newest popup on screen: the key layer's target while it is up. */
    fun topPopup(): WebView? = views.lastOrNull { it.parent != null }

    fun closeTop(): Boolean {
        val top = views.lastOrNull { it.parent != null } ?: return false
        remove(top)
        return true
    }

    /**
     * Recolors every popup's pre-paint background after a
     * night-mode flip, attached or not: a popup colored at
     * creation would otherwise flash the old mode's color on
     * its next navigation.
     */
    fun applyBackgroundToAll(dark: Boolean) {
        for (popup in views.toList()) {
            try {
                activity.applyWebViewBackground(popup, dark)
            } catch (_: Throwable) {
            }
        }
    }

    fun pauseAll() {
        for (popup in views.toList()) {
            try {
                popup.onPause()
            } catch (_: Throwable) {
            }
        }
    }

    fun resumeAll() {
        for (popup in views.toList()) {
            try {
                popup.onResume()
            } catch (_: Throwable) {
            }
        }
    }

    /** For onDestroy: the activity is going away, so destroy inline. */
    fun destroyAll() {
        for (popup in views.toList()) remove(popup, immediate = true)
    }

    private fun popupWebViewClient(popup: WebView, bridge: WebAppBridge, state: PopupState) =
        object : WebViewClient() {

            @Deprecated("Legacy callback for API < 24")
            @Suppress("OVERRIDE_DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                if (NavigationPolicy.isLoginChainUrl(url)) state.loginChain = true
                val result = NavigationPolicy.decideFrame(url).apply(activity, url)
                if (result) removeForExternalLink(popup, state, url) else attachOnce(popup)
                return result
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                val mainFrame = request.isForMainFrame
                if (mainFrame && NavigationPolicy.isLoginChainUrl(url)) state.loginChain = true
                val decision = if (!mainFrame) {
                    NavigationPolicy.decideFrame(url)
                } else {
                    // state.loginChain was just set if this URL is a sign-in page;
                    // otherwise the popup's current page decides.
                    NavigationPolicy.decideMainFrame(
                        url,
                        state.loginChain || NavigationPolicy.isSignInContextUrl(view.url),
                    )
                }
                val result = decision.apply(activity, url)
                if (result && mainFrame) removeForExternalLink(popup, state, url)
                else if (!result) attachOnce(popup)
                return result
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                // onPageStarted is main-frame only and also fires for redirect hops, which
                // skip shouldOverrideUrlLoading. It is the one reliable place to see the
                // popup land on a foreign origin and revoke its bridge trust.
                revokeTrustIfForeign(bridge, url)
                if (NavigationPolicy.isLoginChainUrl(url)) state.loginChain = true
                // blob: and about:blank popups (the share menu's window) never reach
                // shouldOverrideUrlLoading, so this is their only attach trigger.
                attachOnce(popup)
            }

            // Same HTTP sign-in prompt as the main page
            // (HttpAuthDialogs): a popup hitting a 401 asks instead
            // of sitting on the bare error.
            override fun onReceivedHttpAuthRequest(
                view: WebView,
                handler: HttpAuthHandler?,
                host: String?,
                realm: String?,
            ) {
                HttpAuthDialogs.handle(activity, handler, host, realm)
            }

            // Same client-certificate answer as the main page
            // (ClientCertDenial): none sent, and said so, instead
            // of the silent default cancellation.
            override fun onReceivedClientCertRequest(
                view: WebView,
                request: ClientCertRequest?,
            ) {
                ClientCertDenial.handle(activity, request)
            }

            // Same automatic sign-in answer as the main page
            // (LoginRequestNotice): no account used, and said so,
            // instead of a sign-in window sitting stuck. The
            // account and arguments the page supplied are
            // deliberately not passed on.
            override fun onReceivedLoginRequest(
                view: WebView,
                realm: String?,
                account: String?,
                args: String?,
            ) {
                LoginRequestNotice.handle(activity, view.url, realm)
            }

            // Same redirect-loop answer as the main page
            // (RedirectLoopNotice): the load stops and is said so,
            // instead of a sign-in window bouncing silently; Back
            // then closes the window as usual.
            override fun onTooManyRedirects(
                view: WebView?,
                cancelMsg: Message?,
                continueMsg: Message?,
            ) {
                RedirectLoopNotice.handle(activity, view?.url, cancelMsg)
            }

            // Same HTTP-error explanation as the main page
            // (HttpErrorNotice): a sign-in window the site
            // answered 403/500 says so instead of bouncing bare.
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
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M &&
                    LoadErrors.shouldExplain(errorCode, isForMainFrame = true)
                ) {
                    showLoadError(popup, state, failingUrl)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                // A sign-in popup that lost the connection used to
                // sit blank with no hint and no Retry; Back closed
                // it and sign-in started over. Main-frame failures
                // a retry could fix are explained (see LoadErrors);
                // subresources and non-connection failures stay
                // quiet, as on the main page.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    LoadErrors.shouldExplain(error.errorCode, request.isForMainFrame)
                ) {
                    showLoadError(popup, state, request.url?.toString())
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler?,
                error: SslError?,
            ) {
                // A sign-in popup failing its certificate used to go
                // blank with no explanation. Cancelled always,
                // explained by SslDialogs; Retry reloads this popup,
                // closing it hands back to the main page as usual.
                SslDialogs.handle(
                    activity, handler, error,
                    closeLabelRes = R.string.ssl_close_window,
                    onRetry = { popup.reload() },
                    onClose = {
                        remove(popup)
                        reloadMainAfterLogin(state)
                    },
                )
            }

            override fun onSafeBrowsingHit(
                view: WebView,
                request: WebResourceRequest,
                threatType: Int,
                callback: SafeBrowsingResponse,
            ) {
                // Same as the main page (SafeBrowsingDialogs): a
                // flagged sign-in hop is turned back and explained
                // instead of bouncing silently; Back then closes
                // the window as usual.
                SafeBrowsingDialogs.handle(activity, request, threatType, callback)
            }

            // Same form-resend question as the main page
            // (FormResubmitDialogs): Back inside a popup to a
            // form's result asks instead of silently not loading.
            override fun onFormResubmission(
                view: WebView,
                dontResend: Message?,
                resend: Message?,
            ) {
                FormResubmitDialogs.handle(activity, view.url, dontResend, resend)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
                remove(popup)
                reloadMainAfterLogin(state)
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                CookieManager.getInstance().flush()
                view.evaluateJavascript(PageScripts.pageOverrides(activity), null)
                GoogleSignInGuard.check(activity, view, url)
                if (url == null) return
                if (NavigationPolicy.isLoginFinishedUrl(url)) {
                    state.loginChain = false // handled here, so no second reload
                    activity.webViewOrNull?.loadSiteUrl(url)
                    remove(popup)
                } else if (popup.parent != null) {
                    // Re-assert the trap after each sign-in hop and show
                    // where D-pad stepping will start.
                    popup.requestFocus()
                    activity.keypad.primeFocus(popup)
                }
            }
        }

    private fun popupChromeClient(popup: WebView, state: PopupState) =
        object : WebChromeClient() {

            override fun onCloseWindow(window: WebView?) {
                remove(popup)
                reloadMainAfterLogin(state)
            }

            // Same focus answer as the main page, from the other
            // side: only the newest popup on screen may take the
            // keys when its page asks (window.focus()); a covered
            // popup asking must not steal them (PageFocusGate).
            override fun onRequestFocus(view: WebView) {
                if (
                    PageFocusGate.mayTakeFocus(
                        isWindowOnScreen = topPopup() === popup,
                        isAttached = popup.parent != null,
                        activityGone = activity.isFinishing || activity.isDestroyed,
                        fullscreenUp = activity.isFullscreenUp,
                    )
                ) {
                    popup.requestFocus()
                }
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (BuildConfig.EXPERIMENTAL) {
                    Log.d(TAG, "[popup] ${consoleMessage?.message()}")
                }
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                activity.webPermissions.handle(request)
            }

            // Same withdrawal handling as the main page: a
            // cancelled request leaves the shared queue instead
            // of being answered later (WebPermissions.onCanceled).
            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                activity.webPermissions.onCanceled(request)
            }

            // Same location answer as the main page
            // (GeolocationDenial): never shared, said out loud.
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?,
            ) {
                GeolocationDenial.handle(activity, origin, callback)
            }

            // Same page-dialog handling as the main view (JsDialogs):
            // a sign-in popup asking confirm/prompt must be answerable
            // on the keypad too.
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
                fileChooserParams: FileChooserParams?,
            ): Boolean = activity.fileChooser.open(webView, filePathCallback, fileChooserParams)

            // A popup can open a popup: the sign-in chain's next
            // hop, a share window's own link. Without this the
            // default client refuses and window.open() inside a
            // popup silently does nothing. The new popup goes
            // through the same create() as the main page's, so it
            // gets the same routing, bridge and PopupLimit cap;
            // Back closes the newest first, as before.
            // Same fullscreen handling as the main page, owned by
            // this popup so closing the popup cannot strand it.
            override fun onShowCustomView(
                view: android.view.View,
                callback: CustomViewCallback,
            ) {
                activity.showFullscreen(popup, view, callback)
            }

            override fun onHideCustomView() {
                activity.hideFullscreen()
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message,
            ): Boolean = create(resultMsg)
        }

    /**
     * Explains a popup load failure that a retry could fix, with
     * Retry (reload this window, as the certificate dialog does)
     * and Close this window. Non-cancelable, RIGHT softkey
     * consumed, Retry focused — the same shape as the main page's
     * offline dialog. One at a time across all popups, and never
     * for a popup already torn down.
     */
    private fun showLoadError(popup: WebView, state: PopupState, failingUrl: String?) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            if (loadErrorDialog != null || popup !in views) return@runOnUiThread
            val host = try {
                Uri.parse(failingUrl).host
            } catch (_: Exception) {
                null
            }
            val shownHost = JsDialogText.title(
                host, activity.getString(R.string.app_name),
            )
            loadErrorPopup = popup
            loadErrorDialog = MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.offline_title)
                .setMessage(activity.getString(R.string.offline_body_popup, shownHost))
                .setCancelable(false)
                .setPositiveButton(R.string.offline_retry) { _, _ ->
                    loadErrorDialog = null
                    loadErrorPopup = null
                    if (popup in views) popup.reload()
                }
                .setNegativeButton(R.string.ssl_close_window) { _, _ ->
                    loadErrorDialog = null
                    loadErrorPopup = null
                    remove(popup)
                    reloadMainAfterLogin(state)
                }
                .show()
            loadErrorDialog?.rightSoftkeyIsBack(cancelable = false)
            loadErrorDialog?.focusPositiveButton()
        }
    }

    /**
     * Attaches a deferred popup the first time it will render in-app content.
     * Safe to call repeatedly. A popup that was already torn down is never
     * re-attached by a stale callback.
     */
    private fun attachOnce(popup: WebView) {
        if (popup.parent != null) return
        if (popup !in views) return
        try {
            activity.rootLayout.addView(popup)
            popup.requestFocus()
            // Focus can be refused before first layout; ask again posted.
            popup.post { if (popup.parent != null) popup.requestFocus() }
        } catch (t: Throwable) {
            Log.e(TAG, "attachOnce failed", t)
        }
    }

    /**
     * The policy sent a main-frame URL to the browser, so the popup has nothing to
     * render. Remove it while it is still invisible, then refresh the main WebView
     * if the popup was part of a sign-in.
     */
    private fun removeForExternalLink(popup: WebView, state: PopupState, url: String?) {
        if (url == null) return
        val host = try {
            Uri.parse(url).host
        } catch (_: Exception) {
            null
        }
        // Only called after the policy routed this URL out of the app.
        // A popup that never attached is removed whatever the address
        // (hostless mailto:/tel:/intent: ones used to leak a cap slot
        // invisibly); one already on screen only ends for a web
        // address, so a dialer/mail handoff leaves its page to return to.
        if (PopupLimit.shouldRemoveRoutedPopup(popup.parent != null, host != null)) {
            remove(popup)
            reloadMainAfterLogin(state)
        }
    }

    /**
     * Safety net: a sign-in popup that ends without its own onPageFinished leaves the
     * main WebView on the login page. Flush the cookie jar and reload it so a
     * cookie-based login is picked up. Runs at most once per popup, and only for
     * popups that were on the sign-in chain.
     */
    private fun reloadMainAfterLogin(state: PopupState) {
        if (!state.loginChain) return
        state.loginChain = false
        try {
            CookieManager.getInstance().flush()
            activity.webViewOrNull?.loadSiteUrl(SiteConfig.HOME_URL)
        } catch (t: Throwable) {
            Log.e(TAG, "reloadMainAfterLogin failed", t)
        }
    }

    /**
     * Revokes the popup's bridge trust, permanently, when its top frame is on a
     * non-allowlisted http(s) origin. Blank-shell URLs (null, about:, blob:, data:)
     * never revoke: that is the site's own share or export window.
     */
    private fun revokeTrustIfForeign(bridge: WebAppBridge, url: String?) {
        if (url.isNullOrEmpty()) return
        try {
            val uri = Uri.parse(url)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return
            if (scheme != "http" && scheme != "https") return
            val host = uri.host
            if (host != null && !NavigationPolicy.isAllowedHost(host)) {
                Log.w(TAG, "popup reached non-allowlisted origin; bridge trust revoked: $url")
                bridge.revokeTrust()
            }
        } catch (_: Throwable) {
            // Trust bookkeeping must never crash a navigation.
        }
    }

    /**
     * Detaches a popup and destroys it.
     *
     * With immediate = false (the default), used from inside WebView callbacks, the
     * view is detached now and destroy() is posted to the next message-loop pass.
     * Calling destroy() from inside shouldOverrideUrlLoading, onPageFinished,
     * onRenderProcessGone or a download listener crashes newer Chromium builds
     * (it killed the app on Android 15 when a login popup was torn down).
     *
     * immediate = true is for onDestroy(), where no further loop pass is useful.
     */
    private fun remove(popup: WebView, immediate: Boolean = false) {
        try {
            // A load-error dialog for this popup must not outlive it
            // (activity teardown, or the popup closing itself).
            if (loadErrorPopup === popup) {
                loadErrorDialog?.dismiss()
                loadErrorDialog = null
                loadErrorPopup = null
            }
            activity.exitFullscreenIfOwnedBy(popup)
            activity.rootLayout.removeView(popup)
            views.remove(popup)
            if (!immediate) {
                // Hand focus to the next popup, else back to the main page,
                // so keys never land on a detached view or nowhere.
                (topPopup() ?: activity.webViewOrNull)?.requestFocus()
            }
            if (immediate) {
                popup.destroy()
            } else {
                activity.rootLayout.post {
                    try {
                        popup.destroy()
                    } catch (t: Throwable) {
                        Log.e(TAG, "deferred popup destroy failed", t)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error removing popup", e)
        }
    }

    private companion object {
        const val TAG = SiteConfig.LOG_TAG
    }
}
