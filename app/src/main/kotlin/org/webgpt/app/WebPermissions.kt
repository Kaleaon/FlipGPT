package org.webgpt.app

import android.Manifest
import android.util.Log
import android.webkit.PermissionRequest
import androidx.core.app.ActivityCompat

/**
 * Handles the site's camera and microphone requests:
 *  - only for trusted origins (https on a site host, default port),
 *  - the missing Android permission is requested at runtime,
 *  - only what the user actually approved is granted.
 *
 * Main page and popups share this handler, so requests that need a
 * prompt queue in [PermissionQueue] instead of denying whichever
 * one was already waiting on it. Each queued request is re-checked
 * when its turn comes: it may need a different permission than the
 * prompt before it asked for, and by then the user may already have
 * approved everything it needs.
 */
internal class WebPermissions(private val activity: MainActivity) {

    private val queue = PermissionQueue<PermissionRequest>()

    /**
     * The active request was cancelled by its page while the
     * system prompt for it is still up. That prompt's result is
     * discarded when it arrives — never granted to the cancelled
     * request — and only then does the next queued request start
     * its turn, so two prompts never compete.
     */
    private var promptForCancelledActive = false

    fun handle(request: PermissionRequest) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) {
                request.denyQuietly()
                return@runOnUiThread
            }
            try {
                val origin = request.origin
                if (!WebPermissionPolicy.isTrustedOrigin(origin?.scheme, origin?.host, origin?.port ?: -1)) {
                    request.denyQuietly()
                    return@runOnUiThread
                }
                val missing = missingFor(request)
                if (missing.isEmpty()) {
                    grant(request)
                    return@runOnUiThread
                }
                when (queue.add(request)) {
                    PermissionQueue.Add.PROMPT -> prompt(missing)
                    PermissionQueue.Add.QUEUED -> Unit // its turn comes
                    PermissionQueue.Add.FULL -> {
                        request.denyQuietly()
                        activity.longToast(
                            activity.getString(R.string.permission_waiting_full),
                        )
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "onPermissionRequest failed", t)
                // Never leave the page waiting on an answer that is
                // not coming, and never strand the queue behind it.
                val wasActive = queue.remove(request)
                request.denyQuietly()
                if (wasActive) advance()
            }
        }
    }

    /**
     * The page withdrew its camera/microphone request. Neither
     * client used to pass this on, so a cancelled request stayed
     * queued: it held a slot against the cap, and when its turn
     * or its prompt result came it was granted or denied as if
     * the page still wanted it. Now it leaves the queue at once;
     * if its system prompt is already up, that result is
     * discarded on arrival (see [promptForCancelledActive]).
     * Nothing is granted or denied here — a cancelled request is
     * owed no answer.
     */
    fun onCanceled(request: PermissionRequest) {
        activity.runOnUiThread {
            if (queue.cancel(request) == PermissionQueue.Cancel.ACTIVE) {
                promptForCancelledActive = true
            }
        }
    }

    fun onRequestPermissionsResult(requestCode: Int) {
        if (requestCode != RequestCodes.MEDIA_FOR_WEB) return
        if (promptForCancelledActive) {
            // The prompt the user just answered belonged to a
            // request its page had already withdrawn. Discard the
            // result and start the next request's turn instead;
            // if the user granted the Android permission, the
            // next request is simply re-checked against it.
            promptForCancelledActive = false
            if (activity.isFinishing || activity.isDestroyed) release() else advance()
            return
        }
        val request = queue.finishActive() ?: return
        if (activity.isFinishing || activity.isDestroyed) {
            request.denyQuietly()
            release()
        } else {
            grant(request)
            advance()
        }
    }

    /** Denies every request still waiting on its prompt (teardown). */
    fun release() {
        promptForCancelledActive = false
        queue.clear().forEach { it.denyQuietly() }
    }

    /**
     * Starts the turn of the request now active: granted at once if
     * the user has since approved everything it needs, otherwise
     * its own prompt goes up.
     */
    private fun advance() {
        // A cancelled request's prompt is still up; its result
        // starts the next turn, nothing earlier may.
        if (promptForCancelledActive) return
        while (true) {
            val next = queue.activeItem ?: return
            if (activity.isFinishing || activity.isDestroyed) {
                release()
                return
            }
            val missing = missingFor(next)
            if (missing.isNotEmpty()) {
                prompt(missing)
                return
            }
            queue.finishActive()
            grant(next)
        }
    }

    private fun prompt(missing: List<String>) {
        ActivityCompat.requestPermissions(
            activity, missing.toTypedArray(), RequestCodes.MEDIA_FOR_WEB,
        )
    }

    private fun missingFor(request: PermissionRequest): List<String> =
        request.resources
            .mapNotNull(::androidPermissionFor)
            .filterNot(activity::hasPermission)
            .distinct()

    private fun grant(request: PermissionRequest) {
        val granted = request.resources.filter { resource ->
            androidPermissionFor(resource)?.let(activity::hasPermission) == true
        }
        try {
            if (granted.isEmpty()) request.deny() else request.grant(granted.toTypedArray())
        } catch (t: Throwable) {
            Log.e(TAG, "grantWebPermissionRequest failed", t)
        }
    }

    private fun androidPermissionFor(resource: String): String? = when (resource) {
        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
        else -> null
    }

    private fun PermissionRequest.denyQuietly() {
        try {
            deny()
        } catch (ignored: Throwable) {
            // The request may already be answered or its WebView gone.
        }
    }

    private companion object {
        const val TAG = SiteConfig.LOG_TAG
    }
}
