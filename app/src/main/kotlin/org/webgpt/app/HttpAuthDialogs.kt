package org.webgpt.app

import android.text.InputType
import android.view.ViewGroup
import android.webkit.HttpAuthHandler
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * HTTP sign-in prompts (a server answering 401 and asking for a
 * username and password), shown FlipGPT's way.
 *
 * Neither WebView client overrode onReceivedHttpAuthRequest, so the
 * platform default cancelled every such request silently: the page
 * sat on its bare 401 with no explanation and no way to answer on a
 * keypad. Here the asking host is the title, the server's realm is
 * shown bounded ([HttpAuthText]), and both boxes type like the Find
 * box — Center moves from username to password and then signs in,
 * multi-tap types when it is on, and the right softkey backs out.
 *
 * Credentials go only to the handler that asked, only when the user
 * chooses Sign in, and are never stored by FlipGPT. The handler is
 * answered exactly once: backing out, or a finishing activity,
 * cancels it.
 */
internal object HttpAuthDialogs {

    fun handle(
        activity: MainActivity,
        handler: HttpAuthHandler?,
        host: String?,
        realm: String?,
    ) {
        if (handler == null) return
        if (activity.isFinishing || activity.isDestroyed) {
            handler.cancel()
            return
        }
        val username = EditText(activity).apply {
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
            hint = activity.getString(R.string.http_auth_username)
        }
        val password = EditText(activity).apply {
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            hint = activity.getString(R.string.http_auth_password)
        }
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                username,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                password,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        val frame = FrameLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(
                fields,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        val cleanRealm = HttpAuthText.realm(realm)
        val body = if (cleanRealm.isEmpty()) {
            activity.getString(R.string.http_auth_body)
        } else {
            activity.getString(R.string.http_auth_body_realm, cleanRealm)
        }
        var answered = false
        fun answer(signIn: Boolean) {
            if (answered) return
            answered = true
            if (signIn) {
                handler.proceed(
                    username.text?.toString().orEmpty(),
                    password.text?.toString().orEmpty(),
                )
            } else {
                handler.cancel()
            }
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(
                JsDialogText.title(host, activity.getString(R.string.app_name)),
            )
            .setMessage(body)
            .setView(frame)
            .setPositiveButton(R.string.http_auth_sign_in) { _, _ -> answer(true) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> answer(false) }
            .setOnCancelListener { answer(false) }
            .create()
        dialog.rightSoftkeyIsBack()
        dialog.show()
        username.requestFocus()
        // Center in the username box moves to the password box;
        // Center there signs in. Multi-tap types in both when on.
        activity.keypad.wireDialogTextBox(username, dialog) {
            password.requestFocus()
        }
        activity.keypad.wireDialogTextBox(password, dialog) {
            answer(true)
            dialog.dismiss()
        }
    }
}
