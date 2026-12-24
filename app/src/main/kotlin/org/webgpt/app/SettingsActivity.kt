package org.webgpt.app

import android.app.Activity
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import android.util.Log
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.IdRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import org.webgpt.app.webview.UpdateChecker
import org.webgpt.app.webview.WebViewManagerDialog

class SettingsActivity : Activity() {

    private lateinit var checkUpdateButton: Button
    private lateinit var updateStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.AppTheme)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val webViewManagerButton = findViewById<Button>(R.id.webview_manager_button)
        webViewManagerButton.setOnClickListener { showWebViewManager() }
        // Keypad phones have no touch to land the first focus: start on the
        // first control so D-pad Up/Down + Center work immediately. The
        // layout pins the rest of the focus chain with nextFocus* attrs.
        webViewManagerButton.post { webViewManagerButton.requestFocus() }

        // Persists immediately; takes effect after "Apply & restart".
        bindPrefSwitch(R.id.webview_optimize_switch, App.PREF_WEBVIEW_OPTIMIZE, "Optimize WebView")
        // Off by default. MainActivity re-reads it whenever the loading screen
        // appears, so it applies on the next page load without a restart.
        bindPrefSwitch(R.id.loading_progress_switch, App.PREF_LOADING_PROGRESS, "Loading progress bar")
        // Off by default: only for phones whose keypad IME sends raw digits
        // into the page instead of letters. KeypadLayer re-reads it on every
        // key press, so it applies immediately, no restart needed.
        bindPrefSwitch(R.id.multitap_switch, App.PREF_MULTITAP, "Multi-tap keypad typing")

        checkUpdateButton = findViewById(R.id.check_update_button)
        updateStatus = findViewById(R.id.update_status)
        checkUpdateButton.setText(R.string.check_for_updates)
        checkUpdateButton.setOnClickListener { checkForUpdates() }

        findViewById<TextView>(R.id.about_version).text = appVersion

        // The toggles persist on their own. This button restarts the process so
        // changes that need a fresh start (the optimize hook) take effect.
        findViewById<Button>(R.id.apply_button).setOnClickListener { restartApp() }

        // Remove any APK left over from the old in-app update flow.
        UpdateChecker.findDownloadedApk(this)?.delete()
    }

    /** RIGHT softkey (and the End key) = Back, same as the main screen. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_SOFT_RIGHT ||
            event.keyCode == KeyEvent.KEYCODE_ENDCALL) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) finish()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun showWebViewManager() {
        lateinit var dialog: WebViewManagerDialog
        dialog = WebViewManagerDialog(this, DialogInterface.OnDismissListener {
            if (dialog.changedWebView()) {
                Toast.makeText(this, R.string.webview_restart_required, Toast.LENGTH_LONG).show()
                restartApp()
            }
        })
        dialog.show()
    }

    private fun bindPrefSwitch(@IdRes id: Int, key: String, label: String) {
        findViewById<MaterialSwitch>(id).apply {
            contentDescription = label
            isChecked = appPrefs.getBoolean(key, false)
            setOnCheckedChangeListener { _, checked ->
                appPrefs.edit().putBoolean(key, checked).apply()
                Log.i(TAG, "$label -> $checked")
            }
        }
    }

    private fun checkForUpdates() {
        updateStatus.setText(R.string.update_checking)
        checkUpdateButton.isEnabled = false
        UpdateChecker.checkForUpdates(appVersion) { updateAvailable, latestVersion, releaseUrl, errorMessage ->
            runOnUiThread { showUpdateResult(updateAvailable, latestVersion, releaseUrl, errorMessage) }
        }
    }

    private fun showUpdateResult(
        updateAvailable: Boolean,
        latestVersion: String,
        releaseUrl: String?,
        errorMessage: String?
    ) {
        checkUpdateButton.isEnabled = true
        when {
            errorMessage != null -> updateStatus.text = "Check failed: $errorMessage"
            !updateAvailable || releaseUrl == null ->
                updateStatus.text = getString(R.string.update_up_to_date) + " (v$appVersion)"
            else -> {
                updateStatus.text = getString(R.string.update_available, latestVersion)
                val dialog = MaterialAlertDialogBuilder(this)
                    .setTitle("Update available")
                    .setMessage("Version $latestVersion is available. Open the download page in your browser?")
                    .setPositiveButton("Open") { _, _ -> openInBrowser(releaseUrl) }
                    .setNegativeButton("Cancel", null)
                    .show()
                // RIGHT softkey = Back, as in every dialog (see Ui.kt).
                dialog.rightSoftkeyIsBack()
            }
        }
    }

    private val appVersion: String
        @Suppress("DEPRECATION")
        get() = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0"
        } catch (e: PackageManager.NameNotFoundException) {
            "0"
        }

    private companion object {
        const val TAG = "SettingsActivity"
    }
}
