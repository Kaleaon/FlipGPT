package org.webgpt.app.webview

import android.app.Activity
import android.content.DialogInterface
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.webgpt.app.R
import org.webgpt.app.focusPositiveButton
import org.webgpt.app.openInBrowser
import org.webgpt.app.rightSoftkeyIsBack

/**
 * Material AlertDialog that hosts the WebView picker UI.
 *
 * Two tabs:
 *  - **Installed**: every installed WebView provider. Tapping a row saves its
 *    package name to SharedPreferences.
 *  - **Downloader**: [WebViewSource] rows. Each "Download" button opens the
 *    source's page in the browser; the user installs the APK manually.
 *
 * The neutral "Learn more" button opens a second dialog on top of this one that
 * explains why switching WebViews can help (copy button, microphone and
 * performance fixes; Thorium is recommended for Huawei).
 *
 * Dialog stacking: "Understood" dismisses only the info dialog and returns the
 * user to the manager. Tapping outside the info dialog (or pressing back)
 * cancels BOTH dialogs. A non-cancelable manager (the unsupported-WebView gate
 * in MainActivity) stays up either way, so the forced pick cannot be bypassed.
 */
class WebViewManagerDialog @JvmOverloads constructor(
    private val activity: Activity,
    onDismissListener: DialogInterface.OnDismissListener? = null
) : MaterialAlertDialogBuilder(activity) {

    private val installedAdapter: WebViewInstalledAdapter
    private val installedList: RecyclerView
    private val downloaderList: RecyclerView
    private val installedTabButton: View
    private val downloaderTabButton: View
    private val refreshButton: View

    /** The shown manager dialog, so the info dialog can dismiss it on cancel. */
    private var managerDialog: AlertDialog? = null

    /**
     * `android.app.Dialog` has no public `isCancelable()` getter, so the builder
     * remembers the value itself. The info dialog's cancel handler needs it to
     * know whether the manager may be dismissed together with it.
     */
    private var managerCancelable = true

    init {
        val sources = buildSources()
        val view = activity.layoutInflater.inflate(R.layout.dialog_webview_manager, null)

        val tabs = view.findViewById<MaterialButtonToggleGroup>(R.id.tgl_tab)
        val installedTab = view.findViewById<LinearLayout>(R.id.lay_installed)
        val downloaderTab = view.findViewById<LinearLayout>(R.id.lay_downloader)
        installedList = view.findViewById(R.id.lst_installed)
        downloaderList = view.findViewById(R.id.lst_downloader)
        installedTabButton = view.findViewById(R.id.btn_installed)
        downloaderTabButton = view.findViewById(R.id.btn_downloader)
        refreshButton = view.findViewById(R.id.btn_refresh)

        view.findViewById<View>(R.id.txt_unsupported).visibility =
            if (WebViewUtil.isSupported()) View.GONE else View.VISIBLE

        tabs.addOnButtonCheckedListener { group, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val showInstalled = group.indexOfChild(view.findViewById<View>(checkedId)) == 0
            installedTab.visibility = if (showInstalled) View.VISIBLE else View.GONE
            downloaderTab.visibility = if (showInstalled) View.GONE else View.VISIBLE
            // D-pad: land on the newly shown list's first row instead of
            // leaving focus on a hidden view. An empty Installed list
            // has no row to land on, so Refresh takes the focus — the
            // one control that can change that — instead of stranding
            // the cursor on the tab that was just chosen.
            if (!focusFirstRow(if (showInstalled) installedList else downloaderList)) {
                refreshButton.post { refreshButton.requestFocus() }
            }
        }

        installedAdapter = WebViewInstalledAdapter(activity, installedList, view.findViewById<TextView>(R.id.txt_empty))
        installedList.layoutManager = LinearLayoutManager(activity)
        installedList.adapter = installedAdapter
        installedList.itemAnimator = null

        downloaderList.layoutManager = LinearLayoutManager(activity)
        downloaderList.adapter = WebViewDownloaderAdapter(activity, sources.toTypedArray())

        view.findViewById<View>(R.id.btn_refresh).setOnClickListener {
            installedAdapter.reloadData()
            installedAdapter.notifyDataSetChanged()
        }

        setTitle(R.string.webview_manager)
        // A literal English string: Material's default android.R.string.ok is
        // auto-translated by the framework (e.g. "Aceptar"), and this app is English-only.
        setPositiveButton("OK", null)
        // The listener is a placeholder. show() attaches the real one afterwards so
        // that tapping "Learn more" does not auto-dismiss this dialog.
        setNeutralButton(R.string.learn_more, null)
        setOnDismissListener(onDismissListener)
        setView(view)
    }

    /** Remembers the cancelable flag (see [managerCancelable]) and applies it to the dialog. */
    override fun setCancelable(cancelable: Boolean): MaterialAlertDialogBuilder {
        managerCancelable = cancelable
        return super.setCancelable(cancelable)
    }

    /**
     * Shows the manager and re-wires its "Learn more" button. Buttons registered
     * through the builder dismiss the dialog on click; a listener set on the
     * Button after show() does not, which lets the info dialog stack on top.
     */
    override fun show(): AlertDialog {
        val dialog = super.show()
        managerDialog = dialog
        // RIGHT softkey = Back. The non-cancelable forced pick only
        // consumes it, so the softkey cannot bypass that gate.
        dialog.rightSoftkeyIsBack(cancelable = managerCancelable)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { showInfoDialog() }
        wireFocusWrap(dialog)
        // Keypad first: focus the first installed-provider row (or the
        // Refresh button when the list is empty) so Up/Down + Center work
        // without touch. Tabs/OK/Learn more stay reachable by D-pad.
        if (!focusFirstRow(installedList)) {
            dialog.findViewById<View>(R.id.btn_refresh)?.post {
                dialog.findViewById<View>(R.id.btn_refresh)?.requestFocus()
            }
        }
        return dialog
    }

    /**
     * D-pad focus wraps at this dialog's edges, like the menu and
     * Settings: Up from a tab lands on the dialog buttons below,
     * Down from those buttons returns to the tabs, and Left/Right
     * wraps within each pair instead of dead-ending. The middle of
     * the dialog (rows, Refresh) keeps ordinary geometric focus.
     * Button ids are the framework's: button1 = OK (positive, right),
     * button3 = Learn more (neutral, left).
     */
    private fun wireFocusWrap(dialog: AlertDialog) {
        installedTabButton.nextFocusUpId = android.R.id.button3
        downloaderTabButton.nextFocusUpId = android.R.id.button1
        installedTabButton.nextFocusLeftId = R.id.btn_downloader
        downloaderTabButton.nextFocusRightId = R.id.btn_installed
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.apply {
            nextFocusDownId = R.id.btn_installed
            nextFocusLeftId = android.R.id.button1
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            nextFocusDownId = R.id.btn_downloader
            nextFocusRightId = android.R.id.button3
        }
    }

    /** Posts a focus request for [list]'s first row. False if it has none yet. */
    private fun focusFirstRow(list: RecyclerView): Boolean {
        if ((list.adapter?.itemCount ?: 0) == 0) return false
        // Double-post: the first post can run before the RecyclerView has
        // laid out its rows, when there is no child to focus yet.
        list.post {
            list.post {
                (list.findViewHolderForAdapterPosition(0)?.itemView ?: list.getChildAt(0))
                    ?.requestFocus()
            }
        }
        return true
    }

    /** True if the user picked a different WebView than the one currently running (needs a restart). */
    fun changedWebView(): Boolean {
        val selected = installedAdapter.selectedWebView ?: return false
        val current = WebViewUtil.currentProvider ?: return false
        return selected.packageName != current.packageName
    }

    private fun showInfoDialog() {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.webview_info_title)
            .setMessage(R.string.webview_info_body)
            .setPositiveButton(R.string.understood, null)
            .setOnCancelListener {
                if (managerCancelable) managerDialog?.takeIf { it.isShowing }?.dismiss()
            }
            .setOnDismissListener {
                // Back in the manager: land on Learn more again, the
                // control that opened this, instead of wherever the
                // stacked window left the cursor. Skipped when the
                // cancel above took the manager down with it.
                managerDialog?.takeIf { it.isShowing }
                    ?.getButton(AlertDialog.BUTTON_NEUTRAL)
                    ?.let { button -> button.post { button.requestFocus() } }
            }
            .show()
        // RIGHT softkey = Back: cancels, so the handler above still
        // decides whether the manager goes with it. Understood starts
        // focused, like every other dialog, so Center closes it with
        // no touch and no hunting for the cursor first.
        dialog.rightSoftkeyIsBack()
        dialog.focusPositiveButton()
    }

    private fun buildSources(): List<WebViewSource> = listOf(
        WebViewSource(
            WebViewImplementation.GOOGLE,
            "Android System WebView",
            "Google Play Store",
            openOnClick("https://play.google.com/store/apps/details?id=com.google.android.webview"),
            supported = true
        ),
        WebViewSource(
            WebViewImplementation.THORIUM,
            "Thorium WebView",
            "github.com/Alex313031/Thorium-Android",
            openOnClick("https://github.com/Alex313031/Thorium-Android"),
            // Thorium cannot replace the AOSP "com.android.webview" default.
            supported = WebViewUtil.defaultProvider?.packageName != "com.android.webview"
        ),
        WebViewSource(
            WebViewImplementation.MULCH,
            "Mulch WebView",
            "gitlab.com/divested-mobile/mulch",
            openOnClick("https://gitlab.com/divested-mobile/mulch"),
            supported = true
        )
    )

    private fun openOnClick(url: String) = View.OnClickListener { activity.openInBrowser(url) }
}
