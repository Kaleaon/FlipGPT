package org.webgpt.app

import android.net.Uri
import android.text.InputType
import android.view.ViewGroup
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.widget.EditText
import android.widget.FrameLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Page JavaScript dialogs (alert / confirm / prompt / before-unload),
 * shown FlipGPT's way instead of the WebView default.
 *
 * The default dialogs know nothing of this phone: the RIGHT softkey
 * does not back out of them, a confirm can start with OK under a
 * reflex Center press, and a prompt box gets raw digits from the very
 * IME multi-tap typing exists for. Here every dialog backs out with
 * the right softkey (End/Escape too), confirm and leave-page start on
 * the safe button, and the prompt box is wired like the Find box —
 * Center submits, multi-tap types when it is on.
 *
 * Page-supplied text is bounded by [JsDialogText] before it is shown,
 * so a huge message cannot freeze the dialog that must answer it.
 *
 * The page is blocked until its result is answered, so each result is
 * answered exactly once: a button answers it, backing out cancels it,
 * and a finishing activity cancels instead of showing anything.
 */
internal object JsDialogs {

    fun alert(activity: MainActivity, url: String?, message: String?, result: JsResult): Boolean {
        if (activity.isFinishing || activity.isDestroyed) {
            result.cancel()
            return true
        }
        var answered = false
        fun answer() {
            if (answered) return
            answered = true
            result.confirm()
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title(activity, url))
            .setMessage(JsDialogText.message(message))
            .setPositiveButton(android.R.string.ok) { _, _ -> answer() }
            .setOnCancelListener { answer() }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        dialog.focusPositiveButton()
        return true
    }

    fun confirm(activity: MainActivity, url: String?, message: String?, result: JsResult): Boolean =
        confirmLike(
            activity, title(activity, url), JsDialogText.message(message),
            activity.getString(android.R.string.ok),
            activity.getString(android.R.string.cancel),
            result,
        )

    fun beforeUnload(
        activity: MainActivity,
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean = confirmLike(
        activity,
        activity.getString(R.string.js_leave_title),
        JsDialogText.message(message).takeIf { it.isNotBlank() }
            ?: activity.getString(R.string.js_leave_body),
        activity.getString(R.string.js_leave),
        activity.getString(R.string.js_stay),
        result,
    )

    private fun confirmLike(
        activity: MainActivity,
        title: String,
        message: String,
        positive: String,
        negative: String,
        result: JsResult,
    ): Boolean {
        if (activity.isFinishing || activity.isDestroyed) {
            result.cancel()
            return true
        }
        var answered = false
        fun answer(ok: Boolean) {
            if (answered) return
            answered = true
            if (ok) result.confirm() else result.cancel()
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(positive) { _, _ -> answer(true) }
            .setNegativeButton(negative) { _, _ -> answer(false) }
            .setOnCancelListener { answer(false) }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        // Safe side first: a reflex Center must not agree to whatever
        // the page is asking, or leave the page, by accident.
        dialog.focusNegativeButton()
        return true
    }

    fun prompt(
        activity: MainActivity,
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult,
    ): Boolean {
        if (activity.isFinishing || activity.isDestroyed) {
            result.cancel()
            return true
        }
        val input = EditText(activity).apply {
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            setText(JsDialogText.promptDefault(defaultValue))
            setSelection(text.length)
        }
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        val frame = FrameLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(
                input,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        var answered = false
        fun answer(ok: Boolean) {
            if (answered) return
            answered = true
            if (ok) result.confirm(input.text?.toString().orEmpty()) else result.cancel()
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title(activity, url))
            .setMessage(JsDialogText.message(message))
            .setView(frame)
            .setPositiveButton(android.R.string.ok) { _, _ -> answer(true) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> answer(false) }
            .setOnCancelListener { answer(false) }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        input.requestFocus()
        // Center submits, multi-tap types when on — same wiring as
        // the Find box, so the prompt is typeable on this phone.
        activity.keypad.wireDialogTextBox(input, dialog) {
            answer(true)
            dialog.dismiss()
        }
        return true
    }

    /** The page's host, so it is clear who is asking; never a bare URL. */
    private fun title(activity: MainActivity, url: String?): String {
        val host = try {
            Uri.parse(url).host
        } catch (_: Exception) {
            null
        }
        return JsDialogText.title(host, activity.getString(R.string.app_name))
    }
}
