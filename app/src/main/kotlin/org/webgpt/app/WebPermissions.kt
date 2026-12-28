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

    fun onRequestPermissionsResult(requestCode: Int) {
        if (requestCode != RequestCodes.MEDIA_FOR_WEB) return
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
        queue.clear().forEach { it.denyQuietly() }
    }

    /**
     * Starts the turn of the request now active: granted at once if
     * the user has since approved everything it needs, otherwise
     * its own prompt goes up.
     */
    private fun advance() {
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
