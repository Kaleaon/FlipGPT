package org.webgpt.app

import android.net.Uri
import android.os.Message
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The send-that-form-again question, shared by the main page and
 * popups.
 *
 * "Don't send" starts focused, so Center by reflex repeats
 * nothing, and the right softkey backs out the same way. Exactly
 * one of the WebView's two messages is sent, whichever path
 * answers first ([FormResubmission.Settlement]): a button, the
 * right softkey, a second form asking behind the first, or the
 * activity going away all settle as not sent unless the user
 * plainly chose Send again. Nothing about the form — its fields
 * included — is read or kept here; the messages are the WebView's.
 */
internal object FormResubmitDialogs {

    private val gate = FormResubmission.Gate()
    private var dialog: AlertDialog? = null

    /** Settles the question on screen as not sent, if one is up. */
    private var settleDontResend: (() -> Unit)? = null

    /**
     * Asks about resending the form behind [url] (the page being
     * returned to, named by host only). [dontResend] and [resend]
     * are the WebView's messages; exactly one is sent.
     */
    fun handle(
        activity: MainActivity,
        url: String?,
        dontResend: Message?,
        resend: Message?,
    ) {
        val settlement = FormResubmission.Settlement()
        fun settle(choice: FormResubmission.Choice) {
            when (settlement.settle(choice)) {
                FormResubmission.Choice.RESEND -> send(resend)
                FormResubmission.Choice.DONT_RESEND -> send(dontResend)
                null -> Unit
            }
        }
        if (activity.isFinishing || activity.isDestroyed || !gate.tryShow()) {
            // Nowhere to ask, or a question is already up: the safe
            // answer, sent at once so the WebView is never left
            // waiting on a dialog that will not appear.
            settle(FormResubmission.Choice.DONT_RESEND)
            return
        }
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) {
                gate.dismissed()
                settle(FormResubmission.Choice.DONT_RESEND)
                return@runOnUiThread
            }
            val host = JsDialogText.title(
                url?.let { Uri.parse(it).host },
                activity.getString(R.string.app_name),
            )
            settleDontResend = { settle(FormResubmission.Choice.DONT_RESEND) }
            dialog = MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.form_resubmit_title)
                .setMessage(activity.getString(R.string.form_resubmit_body, host))
                .setPositiveButton(R.string.form_resubmit_send) { _, _ ->
                    settle(FormResubmission.Choice.RESEND)
                }
                .setNegativeButton(R.string.form_resubmit_dont_send) { _, _ ->
                    settle(FormResubmission.Choice.DONT_RESEND)
                }
                .setOnCancelListener {
                    settle(FormResubmission.Choice.DONT_RESEND)
                }
                .setOnDismissListener {
                    // A dismissal that answered nothing (the activity
                    // going away) still settles, as not sent.
                    settle(FormResubmission.Choice.DONT_RESEND)
                    dialog = null
                    settleDontResend = null
                    gate.dismissed()
                }
                .show()
            dialog?.rightSoftkeyIsBack()
            dialog?.focusNegativeButton()
        }
    }

    /**
     * Dismisses the question if it is up (the activity is being
     * destroyed), settling it as not sent.
     */
    fun dismiss() {
        settleDontResend?.invoke()
        dialog?.dismiss()
        dialog = null
        settleDontResend = null
        gate.dismissed()
    }

    private fun send(message: Message?) {
        try {
            message?.sendToTarget()
        } catch (_: Throwable) {
            // The WebView that asked may already be gone.
        }
    }
}
