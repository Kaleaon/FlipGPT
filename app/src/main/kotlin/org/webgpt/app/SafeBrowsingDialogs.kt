package org.webgpt.app

import android.os.SystemClock
import android.webkit.SafeBrowsingResponse
import android.webkit.WebResourceRequest
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The Safe Browsing dialog, shared by the main page and popups.
 *
 * The hit is answered first and unconditionally with back-to-safety:
 * this dialog only explains, it never offers to load the flagged
 * page anyway. Answering before the dialog also means the callback
 * is settled exactly once even if the activity goes away while the
 * explanation is up. Only main-frame hits are explained, and
 * repeats are held back by [SafeBrowsing.Gate].
 *
 * Like the certificate dialog it is non-cancelable, the RIGHT
 * softkey is consumed rather than dismissing it, and OK starts
 * focused so Center works with no touch.
 */
internal object SafeBrowsingDialogs {

    private val gate = SafeBrowsing.Gate()
    private var dialog: AlertDialog? = null

    /**
     * Answers [callback] (always back to safety) and, when the hit
     * is the page itself and the gate allows, explains it. [onShow]
     * runs only when the dialog actually goes up (the main page
     * hides its loading overlay there).
     */
    fun handle(
        activity: MainActivity,
        request: WebResourceRequest?,
        threatType: Int,
        callback: SafeBrowsingResponse?,
        onShow: () -> Unit = {},
    ) {
        // Never proceed, whatever happens below.
        try {
            callback?.backToSafety(true)
        } catch (_: Throwable) {
            // The callback may already be answered or its WebView gone.
        }
        if (activity.isFinishing || activity.isDestroyed) return
        if (!SafeBrowsing.shouldExplain(request?.isForMainFrame == true)) return
        val host = request?.url?.host
        val kind = SafeBrowsing.kindFor(threatType)
        if (!gate.tryShow(host, kind, SystemClock.elapsedRealtime())) return
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) {
                gate.dismissed()
                return@runOnUiThread
            }
            onShow()
            val shownHost = JsDialogText.title(
                host, activity.getString(R.string.app_name),
            )
            dialog = MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.safe_browsing_title)
                .setMessage(activity.getString(messageRes(kind), shownHost))
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    dialog = null
                    gate.dismissed()
                }
                .show()
            dialog?.rightSoftkeyIsBack(cancelable = false)
            dialog?.focusPositiveButton()
        }
    }

    /** Dismisses the dialog if it is up (the activity is being destroyed). */
    fun dismiss() {
        dialog?.dismiss()
        dialog = null
        gate.dismissed()
    }

    private fun messageRes(kind: SafeBrowsing.Kind): Int = when (kind) {
        SafeBrowsing.Kind.MALWARE -> R.string.safe_browsing_body_malware
        SafeBrowsing.Kind.PHISHING -> R.string.safe_browsing_body_phishing
        SafeBrowsing.Kind.UNWANTED -> R.string.safe_browsing_body_unwanted
        SafeBrowsing.Kind.UNKNOWN -> R.string.safe_browsing_body_unknown
    }
}
