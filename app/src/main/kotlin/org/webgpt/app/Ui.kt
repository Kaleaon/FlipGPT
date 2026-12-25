package org.webgpt.app

import android.content.Context
import android.content.res.Configuration
import android.view.KeyEvent
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/** True while the system is in night mode. */
internal val Context.isDarkMode: Boolean
    get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES

internal fun Context.longToast(message: CharSequence) {
    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

/**
 * RIGHT softkey (and the End and Escape keys) = Back in a dialog
 * window, which does not map any of them on its own — Escape is Back
 * on the main screen (see KeypadLayer), so it must mean the same in
 * every dialog instead of doing nothing there. Cancelable dialogs
 * cancel (cancel listeners run, same as the Back key);
 * non-cancelable ones only consume the key so none of them can bypass
 * a gate. See KeyRouting.dialogBackAction.
 */
internal fun AlertDialog.rightSoftkeyIsBack(cancelable: Boolean = true) {
    setOnKeyListener { _, keyCode, event ->
        if (keyCode != KeyEvent.KEYCODE_SOFT_RIGHT &&
            keyCode != KeyEvent.KEYCODE_ENDCALL &&
            keyCode != KeyEvent.KEYCODE_ESCAPE) {
            false
        } else {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                KeyRouting.dialogBackAction(cancelable) ==
                KeyRouting.DialogBackAction.CANCEL
            ) {
                cancel()
            }
            true
        }
    }
}

/**
 * Lands D-pad focus on the positive button so Center activates it at
 * once. Posted: requesting focus before the window settles can lose it.
 */
internal fun AlertDialog.focusPositiveButton() {
    val button = getButton(AlertDialog.BUTTON_POSITIVE) ?: return
    button.post { button.requestFocus() }
}

/**
 * Lands D-pad focus on the negative (safe) button, for confirms where
 * Center must not take the consequential choice by reflex — leaving an
 * unsent draft, clearing or pasting text, downloading or installing an
 * update. Posted for the same reason as above.
 */
internal fun AlertDialog.focusNegativeButton() {
    val button = getButton(AlertDialog.BUTTON_NEGATIVE) ?: return
    button.post { button.requestFocus() }
}
