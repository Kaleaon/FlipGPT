package org.webgpt.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Log
import android.widget.Toast

private const val TAG = SiteConfig.LOG_TAG

/**
 * Puts [text] on the clipboard without any feedback of its own.
 *
 * @return true if the clipboard accepted it.
 */
internal fun Context.copyText(text: String): Boolean = try {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text)) != null
} catch (e: Exception) {
    Log.e(TAG, "copyText failed", e)
    false
}

/**
 * Copies shared text so the user can paste it into the prompt box. Android 13+
 * shows its own "Copied" overlay, so the toast is only needed below that.
 *
 * A blank share, or one too long for Paste into message to ever insert
 * ([SharedText]), is refused whole with a toast and the clipboard the
 * user already had is left alone.
 *
 * @return true if the text is on the clipboard ready to paste.
 */
internal fun Context.copyShareToClipboard(text: String): Boolean {
    when (SharedText.action(text)) {
        SharedText.Action.EMPTY -> {
            longToast(getString(R.string.share_in_text_empty))
            return false
        }
        SharedText.Action.TOO_LARGE -> {
            longToast(getString(R.string.share_in_text_too_large, text.length))
            return false
        }
        SharedText.Action.COPY -> Unit
    }
    if (!copyText(text)) {
        longToast(getString(R.string.share_in_text_failed))
        return false
    }
    Log.i(TAG, "Text copied to clipboard")
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, "Text copied — paste it into ${getString(R.string.app_name)}", Toast.LENGTH_LONG).show()
    }
    return true
}
