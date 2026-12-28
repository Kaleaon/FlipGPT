package org.webgpt.app

import android.net.Uri
import android.net.http.SslError
import android.os.SystemClock
import android.webkit.SslErrorHandler
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The certificate-failure dialog, shared by the main page and popups.
 *
 * The load is cancelled first and unconditionally: this dialog only
 * explains, it never offers to continue past a bad certificate.
 * Only failures on the site's own or the sign-in hosts are explained
 * — a stray subresource from somewhere else failing its certificate
 * is dropped quietly, exactly as before, instead of interrupting a
 * working page. Repeats are held back by [SslErrors.Gate].
 *
 * Like the offline dialog it is non-cancelable, the RIGHT softkey is
 * consumed rather than dismissing it, and Retry starts focused so
 * Center works with no touch. Retrying is safe to offer: it loads
 * the same address again and fails the same way if nothing changed.
 */
internal object SslDialogs {

    private val gate = SslErrors.Gate()
    private var dialog: AlertDialog? = null

    /**
     * Answers [handler] (always cancel) and, when the failure is on
     * a site/sign-in host and the gate allows, explains it.
     * [onShow] runs only when the dialog actually goes up (the main
     * page hides its loading overlay there); [onRetry] and [onClose]
     * are the two buttons, labelled Retry and [closeLabelRes].
     */
    fun handle(
        activity: MainActivity,
        handler: SslErrorHandler?,
        error: SslError?,
        closeLabelRes: Int,
        onShow: () -> Unit = {},
        onRetry: () -> Unit,
        onClose: () -> Unit,
    ) {
        // Never proceed, whatever happens below.
        try {
            handler?.cancel()
        } catch (_: Throwable) {
            // The handler may already be answered or its WebView gone.
        }
        if (activity.isFinishing || activity.isDestroyed) return
        val host = try {
            Uri.parse(error?.url).host
        } catch (_: Exception) {
            null
        }
        if (!NavigationPolicy.isAllowedHost(host)) return
        val kind = SslErrors.kindFor(error?.primaryError ?: -1)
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
                .setTitle(R.string.ssl_title)
                .setMessage(activity.getString(messageRes(kind), shownHost))
                .setCancelable(false)
                .setPositiveButton(R.string.offline_retry) { _, _ ->
                    dialog = null
                    gate.retryChosen()
                    onRetry()
                }
                .setNegativeButton(closeLabelRes) { _, _ ->
                    dialog = null
                    gate.dismissed()
                    onClose()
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

    private fun messageRes(kind: SslErrors.Kind): Int = when (kind) {
        SslErrors.Kind.DATE -> R.string.ssl_body_date
        SslErrors.Kind.NAME_MISMATCH -> R.string.ssl_body_mismatch
        SslErrors.Kind.UNTRUSTED -> R.string.ssl_body_untrusted
        SslErrors.Kind.INVALID -> R.string.ssl_body_invalid
    }
}
