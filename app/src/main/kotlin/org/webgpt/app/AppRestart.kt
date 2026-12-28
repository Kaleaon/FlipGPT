package org.webgpt.app

import android.app.Activity
import android.content.Intent
import android.os.Process
import android.webkit.CookieManager

/**
 * Relaunches the app in a fresh process. A new process is required to load a
 * different WebView implementation, because the WebView provider is fixed for
 * the lifetime of a process.
 */
internal fun Activity.restartApp() {
    // Flush preferences before the kill below. apply() only queues its
    // disk write, so a toggle flipped moments earlier (menu or Settings)
    // could die with this process and revert on the fresh launch.
    // Committing one changed value writes the whole file synchronously,
    // queued apply() writes included; an empty or same-value commit
    // writes nothing and would not flush them.
    appPrefs.edit().putLong(App.PREF_RESTART_FLUSH, System.currentTimeMillis()).commit()
    // Same for cookies: they flush on page finish, pause and destroy,
    // but a session cookie refreshed by the page after that (a token
    // rotation, a fresh sign-in completing in-page) is only in memory
    // until the next flush — and the kill below skips onPause/onDestroy
    // entirely, so it would die with this process and the fresh launch
    // could come up signed out. Guarded: restart is also the escape
    // hatch when the WebView provider itself is broken (that is why
    // the picker restarts), and loading CookieManager must never be
    // able to block getting out.
    runCatching { CookieManager.getInstance().flush() }
    packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
        launch.addFlags(
            Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        )
        startActivity(launch)
    }
    finishAffinity()
    Process.killProcess(Process.myPid())
}
