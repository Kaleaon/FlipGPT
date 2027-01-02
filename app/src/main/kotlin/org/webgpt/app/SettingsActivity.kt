package org.webgpt.app

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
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

    /** Verified update waiting on the unknown-sources permission. */
    private var pendingInstall: SelfUpdater.Verified? = null

    /**
     * An update check or download is running. The button is dimmed
     * and its clicks ignored while busy, but it is never disabled:
     * disabling the focused view drops D-pad focus to nothing, and
     * on a keypad phone there is no touch to land it again.
     */
    private var updateBusy = false

    private fun setUpdateBusy(busy: Boolean) {
        updateBusy = busy
        checkUpdateButton.alpha = if (busy) 0.5f else 1f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.AppTheme)
        super.onCreate(savedInstanceState)
        // Same privacy flag as the main screen, before content:
        // with it on, Settings is blank in recents too.
        applyScreenPrivacy(appPrefs.getBoolean(App.PREF_SCREEN_PRIVACY, false))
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
        // On by default: a fresh launch reopens the chat that was
        // left (see LastChat). Turning it off also forgets the
        // stored address, so nothing is kept after opting out.
        bindPrefSwitch(
            R.id.reopen_last_chat_switch, App.PREF_REOPEN_LAST_CHAT,
            "Reopen last chat", default = true,
        ) { checked ->
            if (!checked) {
                // commit(): "Apply & restart" kills the process, and a
                // queued apply() removal could die with it, keeping the
                // address the user just opted out of storing.
                appPrefs.edit().remove(App.PREF_LAST_CHAT).commit()
            }
        }

        // Off by default: the volume rocker stays a volume control
        // unless the user opts into reader-style scrolling.
        // KeypadLayer re-reads it on every press, so it applies
        // immediately; while Read aloud speaks the keys are volume
        // again either way (see VolumeScroll).
        bindPrefSwitch(
            R.id.volume_scroll_switch, App.PREF_VOLUME_SCROLL,
            "Volume keys scroll page",
        )

        // Off by default: screenshots stay available for bug
        // reports. MainActivity re-reads it on resume; this
        // screen applies it to itself at once (see
        // ScreenPrivacy).
        bindPrefSwitch(
            R.id.screen_privacy_switch, App.PREF_SCREEN_PRIVACY,
            "Hide chat in screenshots",
        ) { checked -> applyScreenPrivacy(checked) }

        // Straight to FlipGPT's page in the phone settings:
        // the only place a permission refused for good
        // (camera, microphone, storage) can be granted
        // after all, and a long dig through the phone
        // Settings app list on a keypad without this.
        findViewById<Button>(R.id.app_settings_button)
            .setOnClickListener { openAppSettings() }

        // Saved chats, images and files land in Download;
        // this is the way back to them without digging
        // through a file manager on a keypad (see
        // DownloadsLink for the fallback order).
        findViewById<Button>(R.id.downloads_button)
            .setOnClickListener { openDownloads() }

        // Which keyboard is current decides whether keypad
        // typing sends letters or raw digits into a chat;
        // this is the way to that phone screen without
        // digging through the Settings app on a keypad
        // (see KeyboardSettingsLink for the fallback).
        findViewById<Button>(R.id.keyboard_settings_button)
            .setOnClickListener { openKeyboardSettings() }

        // ChatGPT is a web page: with no connection there
        // is no chat, and reconnecting meant digging
        // through the phone Settings app on a keypad
        // (see WifiSettingsLink for the fallback order).
        findViewById<Button>(R.id.wifi_settings_button)
            .setOnClickListener { openWifiSettings() }

        // Away from a router the chat rides on mobile
        // data; this is the way to that phone screen
        // without digging through the Settings app on a
        // keypad (see MobileNetworkSettingsLink).
        findViewById<Button>(R.id.mobile_network_settings_button)
            .setOnClickListener { openMobileNetworkSettings() }

        // Voice mode and reading aloud are easiest on a
        // headset; this is the way to pair one without
        // digging through the Settings app on a keypad
        // (see BluetoothSettingsLink).
        findViewById<Button>(R.id.bluetooth_settings_button)
            .setOnClickListener { openBluetoothSettings() }

        // Voice mode, reading aloud and the reply-finished
        // buzz depend on the phone sound settings; this is
        // the way there without digging through the Settings
        // app on a keypad (see SoundSettingsLink).
        findViewById<Button>(R.id.sound_settings_button)
            .setOnClickListener { openSoundSettings() }

        // Brightness and how soon the screen sleeps decide
        // whether a long reply stays readable; this is the
        // way there without digging through the Settings
        // app on a keypad (see DisplaySettingsLink).
        findViewById<Button>(R.id.display_settings_button)
            .setOnClickListener { openDisplaySettings() }

        // Saved chats, downloads and the page cache fill a
        // small phone; this is the way to see what is taking
        // the space without digging through the Settings app
        // on a keypad (see StorageSettingsLink).
        findViewById<Button>(R.id.storage_settings_button)
            .setOnClickListener { openStorageSettings() }

        // Large text, magnification and the speech voice are
        // phone-wide switches; this is the way to them
        // without digging through the Settings app on a
        // keypad (see AccessibilitySettingsLink).
        findViewById<Button>(R.id.accessibility_settings_button)
            .setOnClickListener { openAccessibilitySettings() }

        // Keep screen on and voice mode draw on a small
        // battery, and battery saver can throttle the
        // page; this is the way to that phone screen
        // without digging through the Settings app on a
        // keypad (see BatterySettingsLink).
        findViewById<Button>(R.id.battery_settings_button)
            .setOnClickListener { openBatterySettings() }

        // Whether FlipGPT may alert, buzz or stay silent
        // is a phone-wide switch; this is the way to that
        // phone screen without digging through the
        // Settings app on a keypad (see
        // NotificationSettingsLink).
        findViewById<Button>(R.id.notification_settings_button)
            .setOnClickListener { openNotificationSettings() }

        // A wrong clock or time zone can break sign-in and
        // secure connections; this is the way to that phone
        // screen without digging through the Settings app
        // on a keypad (see DateTimeSettingsLink).
        findViewById<Button>(R.id.date_time_settings_button)
            .setOnClickListener { openDateTimeSettings() }

        // Whether location is on at all is a phone-wide
        // switch a page request cannot change; this is
        // the way to that phone screen without digging
        // through the Settings app on a keypad (see
        // LocationSettingsLink).
        findViewById<Button>(R.id.location_settings_button)
            .setOnClickListener { openLocationSettings() }

        // The phone language steers the page, keyboard
        // suggestions and the reading voice; this is the
        // way to that phone screen without digging
        // through the Settings app on a keypad (see
        // LanguageSettingsLink).
        findViewById<Button>(R.id.language_settings_button)
            .setOnClickListener { openLanguageSettings() }

        // FlipGPT stays signed in, so the screen lock is
        // what guards the chat, and the install-updates
        // permission lives on the same phone screen;
        // this is the way there without digging through
        // the Settings app on a keypad (see
        // SecuritySettingsLink).
        findViewById<Button>(R.id.security_settings_button)
            .setOnClickListener { openSecuritySettings() }

        // Microphone, camera and location permissions
        // a chat page can ask for are decided on the
        // phone privacy screen; this is the way there
        // without digging through the Settings app on
        // a keypad (see PrivacySettingsLink).
        findViewById<Button>(R.id.privacy_settings_button)
            .setOnClickListener { openPrivacySettings() }

        // The Android version, build and model a bug
        // report asks for sit on the phone about
        // screen; this is the way there without
        // digging through the Settings app on a
        // keypad (see DeviceInfoSettingsLink).
        findViewById<Button>(R.id.device_info_settings_button)
            .setOnClickListener { openDeviceInfoSettings() }

        // Airplane mode left on means no chat at
        // all and looks like the page is broken;
        // this is the way to that switch without
        // digging through the Settings app on a
        // keypad (see AirplaneModeSettingsLink).
        findViewById<Button>(R.id.airplane_mode_settings_button)
            .setOnClickListener { openAirplaneModeSettings() }

        // The words the keypad has learned steer
        // every typed message; this is the way to
        // that list without digging through the
        // Settings app on a keypad (see
        // UserDictionarySettingsLink).
        findViewById<Button>(R.id.user_dictionary_settings_button)
            .setOnClickListener { openUserDictionarySettings() }

        // A spoken or video reply is only as
        // readable as the captions under it; this
        // is the way to caption size and style
        // without digging through the Settings
        // app on a keypad (see
        // CaptioningSettingsLink).
        findViewById<Button>(R.id.captioning_settings_button)
            .setOnClickListener { openCaptioningSettings() }

        // A VPN left on (or dropped) can stop
        // chats loading; this is the way to its
        // switch without digging through the
        // Settings app on a keypad (see
        // VpnSettingsLink).
        findViewById<Button>(R.id.vpn_settings_button)
            .setOnClickListener { openVpnSettings() }

        // On a metered plan a page that will not
        // load may have run into the data limit;
        // this is the way to the usage screen
        // without digging through the Settings
        // app on a keypad (see
        // DataUsageSettingsLink).
        findViewById<Button>(R.id.data_usage_settings_button)
            .setOnClickListener { openDataUsageSettings() }

        // Staying signed in rides on the phone
        // account, so sync left off can leave
        // sign-in stale; this is the way to that
        // switch without digging through the
        // Settings app on a keypad (see
        // SyncSettingsLink).
        findViewById<Button>(R.id.sync_settings_button)
            .setOnClickListener { openSyncSettings() }

        // Read last reply aloud speaks with the
        // phone voice, so a missing voice or a
        // wrong speed is fixed on the phone
        // text-to-speech screen; this is the way
        // there without digging through the
        // Settings app on a keypad (see
        // TtsSettingsLink).
        findViewById<Button>(R.id.tts_settings_button)
            .setOnClickListener { openTtsSettings() }

        // Every chat renders inside the phone
        // WebView, so a stale or broken provider
        // can leave pages blank; this is the way
        // to that screen without digging through
        // the Settings app on a keypad (see
        // WebViewSettingsLink).
        findViewById<Button>(R.id.webview_settings_button)
            .setOnClickListener { openWebViewSettings() }

        // Signing in means typing an email and
        // password on a keypad, so which autofill
        // service the phone uses decides whether
        // they are remembered; this is the way to
        // that screen without digging through the
        // Settings app on a keypad (see
        // AutofillSettingsLink).
        findViewById<Button>(R.id.autofill_settings_button)
            .setOnClickListener { openAutofillSettings() }

        // A link in a reply opens in the phone
        // default browser, so a wrong default (or
        // a chooser every time) is fixed on the
        // default apps screen; this is the way
        // there without digging through the
        // Settings app on a keypad (see
        // DefaultAppsSettingsLink).
        findViewById<Button>(R.id.default_apps_settings_button)
            .setOnClickListener { openDefaultAppsSettings() }

        // Print chat hands the conversation to
        // the phone print service, so a printer
        // service left off leaves nothing to
        // print to; this is the way to that
        // screen without digging through the
        // Settings app on a keypad (see
        // PrintSettingsLink).
        findViewById<Button>(R.id.print_settings_button)
            .setOnClickListener { openPrintSettings() }

        // Self-update needs FlipGPT allowed to
        // install unknown apps; this is the way
        // to that switch outside an update,
        // without digging through the Settings
        // app on a keypad (see
        // UnknownAppsSettingsLink).
        findViewById<Button>(R.id.unknown_apps_settings_button)
            .setOnClickListener { openUnknownAppsSettings() }

        // Voice mode talks through the phone
        // voice input service, so a missing
        // service or wrong language is fixed
        // on that screen; this is the way
        // there without digging through the
        // Settings app on a keypad (see
        // VoiceInputSettingsLink).
        findViewById<Button>(R.id.voice_input_settings_button)
            .setOnClickListener { openVoiceInputSettings() }

        // Mobile data rides on the phone APN,
        // so a wrong one leaves chats unable
        // to load away from Wi-Fi; this is
        // the way to that screen without
        // digging through the Settings app
        // on a keypad (see ApnSettingsLink).
        findViewById<Button>(R.id.apn_settings_button)
            .setOnClickListener { openApnSettings() }

        // Do Not Disturb left on can silence
        // the reply-finished buzz and
        // read-aloud while FlipGPT looks
        // switched on; this is the way to
        // that screen without digging
        // through the Settings app on a
        // keypad (see
        // DoNotDisturbSettingsLink).
        findViewById<Button>(R.id.do_not_disturb_settings_button)
            .setOnClickListener { openDoNotDisturbSettings() }

        // Battery optimization can put
        // FlipGPT to sleep in the
        // background, stalling a long reply
        // or swallowing its finished buzz;
        // this is the way to that screen
        // without digging through the
        // Settings app on a keypad (see
        // BatteryOptimizationSettingsLink).
        findViewById<Button>(R.id.battery_optimization_settings_button)
            .setOnClickListener { openBatteryOptimizationSettings() }

        // Which home app the phone uses
        // decides whether the FlipGPT
        // widget or shortcut can be placed
        // or reached; this is the way to
        // that screen without digging
        // through the Settings app on a
        // keypad (see HomeSettingsLink).
        findViewById<Button>(R.id.home_settings_button)
            .setOnClickListener { openHomeSettings() }

        // When a page misbehaves, the
        // WebView and USB debugging
        // switches live in developer
        // options; this is the way to
        // that screen without digging
        // through the Settings app on a
        // keypad (see
        // DeveloperOptionsSettingsLink).
        findViewById<Button>(R.id.developer_options_settings_button)
            .setOnClickListener { openDeveloperOptionsSettings() }

        // When a page misbehaves, clearing
        // the WebView provider cache or
        // data from the all-apps list is
        // often the fix; this is the way
        // to that list without digging
        // through the Settings app on a
        // keypad (see AllAppsSettingsLink).
        findViewById<Button>(R.id.all_apps_settings_button)
            .setOnClickListener { openAllAppsSettings() }

        // Voice chat and the Call key sit
        // alongside ordinary phone calls, so
        // call waiting, forwarding or
        // voicemail options can decide
        // whether a call interrupts a chat;
        // this is the way to that screen
        // without digging through the
        // Settings app on a keypad (see
        // CallSettingsLink).
        findViewById<Button>(R.id.call_settings_button)
            .setOnClickListener { openCallSettings() }

        // The phone connection FlipGPT
        // chats over is also what a hotspot
        // shares with a computer or tablet
        // nearby; this is the way to that
        // screen without digging through
        // the Settings app on a keypad (see
        // TetheringSettingsLink).
        findViewById<Button>(R.id.tethering_settings_button)
            .setOnClickListener { openTetheringSettings() }

        // Signing in to ChatGPT with Google
        // is easier when that account is
        // already on the phone; this is the
        // way to add it without digging
        // through the Settings app on a
        // keypad (see AddAccountSettingsLink).
        findViewById<Button>(R.id.add_account_settings_button)
            .setOnClickListener { openAddAccountSettings() }

        // A long reply is easier to read on
        // a bigger screen than the flip
        // display; this is the way to start
        // a cast without digging through
        // the Settings app on a keypad
        // (see CastSettingsLink).
        findViewById<Button>(R.id.cast_settings_button)
            .setOnClickListener { openCastSettings() }

        // Sharing a chat link by tapping
        // phones together, or pairing a
        // headset for voice chat by tap,
        // needs NFC on; this is the way to
        // its switch without digging
        // through the Settings app on a
        // keypad (see NfcSettingsLink).
        findViewById<Button>(R.id.nfc_settings_button)
            .setOnClickListener { openNfcSettings() }

        // Paying by tapping the phone needs
        // a payment app chosen as the
        // tap-to-pay default; this is the
        // way to that choice without
        // digging through the Settings app
        // on a keypad (see
        // NfcPaymentSettingsLink).
        findViewById<Button>(R.id.nfc_payment_settings_button)
            .setOnClickListener { openNfcPaymentSettings() }

        // This phone is driven by its
        // keypad, so the physical-keyboard
        // options matter here; this is the
        // way to them without digging
        // through the Settings app on a
        // keypad (see
        // HardKeyboardSettingsLink).
        findViewById<Button>(R.id.hard_keyboard_settings_button)
            .setOnClickListener { openHardKeyboardSettings() }

        // Reading a long reply after dark
        // is easier with night light on;
        // this is the way to that switch
        // without digging through the
        // Settings app on a keypad (see
        // NightDisplaySettingsLink).
        findViewById<Button>(R.id.night_display_settings_button)
            .setOnClickListener { openNightDisplaySettings() }

        // Saved chats and downloads fill
        // the phone up; the memory card is
        // where room gets freed, and this
        // is the way to that screen without
        // digging through the Settings app
        // on a keypad (see
        // MemoryCardSettingsLink).
        findViewById<Button>(R.id.memory_card_settings_button)
            .setOnClickListener { openMemoryCardSettings() }

        // Left open while charging, the
        // phone can show a screensaver
        // instead of a glaring chat; this
        // is the way to that switch
        // without digging through the
        // Settings app on a keypad (see
        // DreamSettingsLink).
        findViewById<Button>(R.id.dream_settings_button)
            .setOnClickListener { openDreamSettings() }

        // Holding a key to jump straight
        // to an app is worth setting up on
        // a keypad phone; this is the way
        // to that screen without digging
        // through the Settings app on a
        // keypad (see
        // QuickLaunchSettingsLink).
        findViewById<Button>(R.id.quick_launch_settings_button)
            .setOnClickListener { openQuickLaunchSettings() }

        // Chats stay signed in on this
        // phone, so a lock on the phone
        // itself keeps them private; this
        // is the way to that setup
        // without digging through the
        // Settings app on a keypad (see
        // PhoneLockSettingsLink).
        findViewById<Button>(R.id.phone_lock_settings_button)
            .setOnClickListener { openPhoneLockSettings() }

        // Typing a few letters to find an
        // app or setting beats stepping
        // long lists on a keypad; this is
        // the way to what phone search
        // covers without digging through
        // the Settings app (see
        // SearchSettingsLink).
        findViewById<Button>(R.id.search_settings_button)
            .setOnClickListener { openSearchSettings() }

        // When a chat will not load, the
        // wireless switches are the first
        // thing worth checking; this is the
        // way to them without digging
        // through the Settings app on a
        // keypad (see WirelessSettingsLink).
        findViewById<Button>(R.id.wireless_settings_button)
            .setOnClickListener { openWirelessSettings() }

        // With no signal, picking a network
        // operator by hand is sometimes the
        // only way back online; this is the
        // way to that screen without digging
        // through the Settings app on a
        // keypad (see
        // NetworkOperatorSettingsLink).
        findViewById<Button>(R.id.network_operator_settings_button)
            .setOnClickListener { openNetworkOperatorSettings() }

        // A watch or helper that reads
        // notifications only works once it
        // is granted notification access;
        // this is the way to that screen
        // without digging through the
        // Settings app on a keypad (see
        // NotificationListenerSettingsLink).
        findViewById<Button>(R.id.notification_listener_settings_button)
            .setOnClickListener { openNotificationListenerSettings() }

        // A helper that floats over other
        // apps only works once allowed to
        // draw over them; this is the way
        // to that screen without digging
        // through the Settings app on a
        // keypad (see OverlaySettingsLink).
        findViewById<Button>(R.id.overlay_settings_button)
            .setOnClickListener { openOverlaySettings() }

        // A helper that watches which apps
        // are in use only works once granted
        // usage access; this is the way to
        // that screen without digging through
        // the Settings app on a keypad (see
        // UsageAccessSettingsLink).
        findViewById<Button>(R.id.usage_access_settings_button)
            .setOnClickListener { openUsageAccessSettings() }

        // A helper that changes phone-wide
        // settings only works once allowed
        // to modify system settings; this is
        // the way to that screen without
        // digging through the Settings app
        // on a keypad (see WriteSettingsLink).
        findViewById<Button>(R.id.write_settings_button)
            .setOnClickListener { openWriteSettings() }

        // A helper that silences the phone
        // on a schedule only works once
        // granted Do Not Disturb access;
        // this is the way to that screen
        // without digging through the
        // Settings app on a keypad (see
        // DndAccessSettingsLink).
        findViewById<Button>(R.id.dnd_access_settings_button)
            .setOnClickListener { openDndAccessSettings() }

        // A Wi-Fi network needing a fixed address,
        // gateway or DNS server set by hand is set up
        // on the phone Wi-Fi IP screen; this is the
        // way to that screen without digging through
        // the Settings app on a keypad (see
        // WifiIpSettingsLink).
        findViewById<Button>(R.id.wifi_ip_settings_button)
            .setOnClickListener { openWifiIpSettings() }

        // On a metered plan, Data Saver stops other
        // apps spending the allowance in the
        // background; this is the way to that screen
        // without digging through the Settings app
        // on a keypad (see DataSaverSettingsLink).
        findViewById<Button>(R.id.data_saver_settings_button)
            .setOnClickListener { openDataSaverSettings() }

        // A headset for voice chats or a Bluetooth
        // keyboard only works once paired; this is
        // the way to that screen without digging
        // through the Settings app on a keypad (see
        // PairingSettingsLink).
        findViewById<Button>(R.id.pairing_settings_button)
            .setOnClickListener { openPairingSettings() }

        // FlipGPT can run in a different language
        // from the rest of the phone on newer
        // phones; this is the way to that screen
        // without digging through the Settings
        // app on a keypad (see
        // AppLanguageSettingsLink).
        findViewById<Button>(R.id.app_language_settings_button)
            .setOnClickListener { openAppLanguageSettings() }

        // ChatGPT links from other apps can open in
        // FlipGPT; this is the way to choose whether
        // they should without digging through the
        // Settings app on a keypad (see
        // OpenByDefaultSettingsLink).
        findViewById<Button>(R.id.open_by_default_settings_button)
            .setOnClickListener { openOpenByDefaultSettings() }

        // On newer phones an assistant app can adjust
        // other apps' notifications; this is the way
        // to choose that assistant (or none) without
        // digging through the Settings app on a
        // keypad (see NotificationAssistantSettingsLink).
        findViewById<Button>(R.id.notification_assistant_settings_button)
            .setOnClickListener { openNotificationAssistantSettings() }

        // On newer phones wider file access is a
        // per-app choice; this is the way to that
        // screen without digging through the
        // Settings app on a keypad (see
        // AllFilesAccessSettingsLink).
        findViewById<Button>(R.id.all_files_access_settings_button)
            .setOnClickListener { openAllFilesAccessSettings() }

        // Priority mode decides what may break
        // through Do Not Disturb; this is the way
        // to that screen without digging through
        // the Settings app on a keypad (see
        // ZenModePrioritySettingsLink).
        findViewById<Button>(R.id.zen_mode_priority_settings_button)
            .setOnClickListener { openZenModePrioritySettings() }

        checkUpdateButton = findViewById(R.id.check_update_button)
        updateStatus = findViewById(R.id.update_status)
        checkUpdateButton.setText(R.string.check_for_updates)
        checkUpdateButton.setOnClickListener { checkForUpdates() }

        findViewById<TextView>(R.id.about_version).text = appVersion

        // One press puts the version, package, Android
        // release and phone model on the clipboard for a
        // bug report, instead of typing them off this
        // screen on a keypad. Nothing about the chat or
        // the account is part of it (see AppInfoText).
        findViewById<Button>(R.id.copy_version_button)
            .setOnClickListener { copyVersionInfo() }

        // The fork credit, MIT licence and unofficial-client
        // notice, readable in the app instead of only in the
        // README, with the source links copyable rather than
        // typed off the screen (see AboutNotice).
        findViewById<Button>(R.id.about_source_button)
            .setOnClickListener { showAboutSource() }

        // The toggles persist on their own. This button restarts the process so
        // changes that need a fresh start (the optimize hook) take effect.
        findViewById<Button>(R.id.apply_button).setOnClickListener { restartApp() }

        // Remove any APK left over from the old in-app update flow.
        UpdateChecker.findDownloadedApk(this)?.delete()

        // Arrived from the menu's Check for updates entry: land on
        // the update button with the check already running, instead
        // of making the user step down the screen to it. Only on a
        // fresh create, so a recreation does not re-check.
        // Arrived from the menu's WebView provider entry: open
        // the picker straight away instead of landing on its
        // button. Fresh create only, like the update check, and
        // it wins if both extras somehow arrive together.
        val openWebViewManager = savedInstanceState == null &&
            intent.getBooleanExtra(EXTRA_WEBVIEW_MANAGER, false)
        if (openWebViewManager) {
            webViewManagerButton.post {
                if (!isFinishing && !isDestroyed) showWebViewManager()
            }
        }
        if (!openWebViewManager && savedInstanceState == null &&
            intent.getBooleanExtra(EXTRA_CHECK_UPDATES, false)
        ) {
            checkUpdateButton.post {
                if (isFinishing || isDestroyed) return@post
                checkUpdateButton.requestFocus()
                checkForUpdates()
            }
        }
    }

    companion object {
        private const val TAG = "SettingsActivity"

        /** Menu entry asks Settings to run the update check on arrival. */
        const val EXTRA_CHECK_UPDATES = "check_updates"

        /** Menu entry asks Settings to open the WebView picker on arrival. */
        const val EXTRA_WEBVIEW_MANAGER = "webview_manager"
    }

    /**
     * RIGHT softkey (and the End and Escape keys) = Back, same as the
     * main screen and every dialog.
     * Left/Right on a focused switch turns it off/on (the direction
     * the thumb would move); pressing toward the state it is already
     * in falls through to the layout's pinned Left/Right focus chain,
     * so the same keys also move between controls, wrapping at the
     * ends like Up/Down. Done explicitly: MaterialSwitch does not
     * promise the framework Switch key behaviour.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_SOFT_RIGHT ||
            event.keyCode == KeyEvent.KEYCODE_ENDCALL ||
            event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) finish()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
        ) {
            val switch = currentFocus as? MaterialSwitch
            if (switch != null) {
                val wantChecked = event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                if (switch.isChecked != wantChecked) {
                    switch.isChecked = wantChecked
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun applyScreenPrivacy(enabled: Boolean) {
        val secure = window.attributes.flags and
            WindowManager.LayoutParams.FLAG_SECURE != 0
        when (ScreenPrivacy.action(enabled, secure)) {
            ScreenPrivacy.Action.SET ->
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            ScreenPrivacy.Action.CLEAR ->
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            ScreenPrivacy.Action.NONE -> Unit
        }
    }

    private fun openAppSettings() {
        val uri = AppSettingsLink.packageUri(packageName)
        if (uri == null) {
            Toast.makeText(this, R.string.app_settings_failed, Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse(uri)),
            )
        } catch (e: Exception) {
            // A phone with no app-settings screen (or one
            // that refuses the jump) must not crash Settings;
            // say so and stay here.
            Log.e(TAG, "app settings failed", e)
            Toast.makeText(this, R.string.app_settings_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun openDownloads() {
        for (action in DownloadsLink.actions(Build.VERSION.SDK_INT)) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No downloads app (or no folder picker) on
                // this phone: fall through to the next way
                // in instead of crashing Settings.
                Log.e(TAG, "open downloads failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.downloads_failed, Toast.LENGTH_LONG).show()
    }

    private fun openKeyboardSettings() {
        for (action in KeyboardSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No keyboard screen on this phone: fall
                // through to the general phone settings
                // instead of crashing Settings.
                Log.e(TAG, "open keyboard settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.keyboard_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openWifiSettings() {
        for (action in WifiSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No Wi-Fi screen on this phone: fall
                // through to the wider network settings,
                // then the general phone settings, instead
                // of crashing Settings.
                Log.e(TAG, "open Wi-Fi settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.wifi_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openMobileNetworkSettings() {
        for (action in MobileNetworkSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No mobile network screen on this phone:
                // fall through to the wider network
                // settings, then the general phone
                // settings, instead of crashing Settings.
                Log.e(TAG, "open mobile network settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.mobile_network_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openBluetoothSettings() {
        for (action in BluetoothSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No Bluetooth screen on this phone: fall
                // through to the wider wireless settings,
                // then the general phone settings, instead
                // of crashing Settings.
                Log.e(TAG, "open Bluetooth settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.bluetooth_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openSoundSettings() {
        for (action in SoundSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No sound screen on this phone: fall through
                // to the general phone settings, instead of
                // crashing Settings.
                Log.e(TAG, "open sound settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.sound_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDisplaySettings() {
        for (action in DisplaySettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No display screen on this phone: fall through
                // to the general phone settings, instead of
                // crashing Settings.
                Log.e(TAG, "open display settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.display_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openStorageSettings() {
        for (action in StorageSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No storage screen on this phone: fall through
                // to the next screen, instead of crashing
                // Settings.
                Log.e(TAG, "open storage settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.storage_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openAccessibilitySettings() {
        for (action in AccessibilitySettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No accessibility screen on this phone: fall
                // through to the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open accessibility settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.accessibility_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openBatterySettings() {
        for (action in BatterySettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No battery screen on this phone: fall through
                // to the next screen, instead of crashing
                // Settings.
                Log.e(TAG, "open battery settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.battery_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openNotificationSettings() {
        for (action in NotificationSettingsLink.actions()) {
            try {
                val intent = Intent(action)
                if (NotificationSettingsLink.needsPackage(action)) {
                    intent.putExtra(
                        NotificationSettingsLink.EXTRA_APP_PACKAGE,
                        packageName,
                    )
                }
                startActivity(intent)
                return
            } catch (e: Exception) {
                // No notification screen on this phone: fall
                // through to the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open notification settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.notification_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDateTimeSettings() {
        for (action in DateTimeSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No date and time screen on this phone:
                // fall through to the general phone
                // settings, instead of crashing Settings.
                Log.e(TAG, "open date and time settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.date_time_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openLocationSettings() {
        for (action in LocationSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No location screen on this phone: fall
                // through to the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open location settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.location_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openLanguageSettings() {
        for (action in LanguageSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No language screen on this phone: fall
                // through to the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open language settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.language_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openSecuritySettings() {
        for (action in SecuritySettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No security screen on this phone: fall
                // through to the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open security settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.security_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openPrivacySettings() {
        for (action in PrivacySettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No privacy screen on this phone: fall
                // through to the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open privacy settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.privacy_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDeviceInfoSettings() {
        for (action in DeviceInfoSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No about screen on this phone: fall
                // through to the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open about phone settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.device_info_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openAirplaneModeSettings() {
        for (action in AirplaneModeSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No airplane mode screen on this phone:
                // fall through to the general phone
                // settings, instead of crashing Settings.
                Log.e(TAG, "open airplane mode settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.airplane_mode_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openUserDictionarySettings() {
        for (action in UserDictionarySettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No user dictionary screen on this
                // phone: fall through to the general
                // phone settings, instead of crashing
                // Settings.
                Log.e(TAG, "open user dictionary settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.user_dictionary_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openCaptioningSettings() {
        for (action in CaptioningSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No caption screen on this phone:
                // fall through to the general phone
                // settings, instead of crashing
                // Settings.
                Log.e(TAG, "open caption settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.captioning_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openVpnSettings() {
        for (action in VpnSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No VPN screen on this phone:
                // fall through to the general phone
                // settings, instead of crashing
                // Settings.
                Log.e(TAG, "open VPN settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.vpn_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDataUsageSettings() {
        for (action in DataUsageSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No data usage screen on this phone:
                // fall through to the general phone
                // settings, instead of crashing
                // Settings.
                Log.e(TAG, "open data usage settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.data_usage_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openSyncSettings() {
        for (action in SyncSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No sync screen on this phone:
                // fall through to the general phone
                // settings, instead of crashing
                // Settings.
                Log.e(TAG, "open sync settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.sync_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openTtsSettings() {
        for (action in TtsSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No text-to-speech screen on this
                // phone: fall through to the
                // accessibility screen, then the
                // general phone settings, instead
                // of crashing Settings.
                Log.e(TAG, "open text-to-speech settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.tts_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openWebViewSettings() {
        for (action in WebViewSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No WebView screen on this phone:
                // fall through to the general phone
                // settings, instead of crashing
                // Settings.
                Log.e(TAG, "open WebView settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.webview_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openAutofillSettings() {
        for (action in AutofillSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No autofill screen on this phone:
                // fall through to the general phone
                // settings, instead of crashing
                // Settings.
                Log.e(TAG, "open autofill settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.autofill_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDefaultAppsSettings() {
        for (action in DefaultAppsSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No default apps screen on this
                // phone: fall through to the general
                // phone settings, instead of
                // crashing Settings.
                Log.e(TAG, "open default apps settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.default_apps_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openPrintSettings() {
        for (action in PrintSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No printing screen on this phone:
                // fall through to the general phone
                // settings, instead of crashing
                // Settings.
                Log.e(TAG, "open printing settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.print_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openUnknownAppsSettings() {
        for (action in UnknownAppsSettingsLink.actions()) {
            try {
                val intent = Intent(action)
                if (action ==
                    UnknownAppsSettingsLink
                        .ACTION_MANAGE_UNKNOWN_APP_SOURCES
                ) {
                    // Name FlipGPT itself, so this
                    // lands on FlipGPT's own switch
                    // instead of the list of apps.
                    intent.data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
                return
            } catch (e: Exception) {
                // No unknown-apps screen on this
                // phone: fall through to the
                // general phone settings, instead
                // of crashing Settings.
                Log.e(TAG, "open unknown apps settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.unknown_apps_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openVoiceInputSettings() {
        for (action in VoiceInputSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No voice input screen on this
                // phone: fall through to the
                // input-method screen, then the
                // general phone settings, instead
                // of crashing Settings.
                Log.e(TAG, "open voice input settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.voice_input_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openApnSettings() {
        for (action in ApnSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No APN screen on this phone:
                // fall through to the mobile
                // network screen, then the
                // general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open APN settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.apn_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDoNotDisturbSettings() {
        for (action in DoNotDisturbSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No Do Not Disturb screen on
                // this phone: fall through to
                // the sound screen, then the
                // general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open Do Not Disturb settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.do_not_disturb_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openBatteryOptimizationSettings() {
        for (action in BatteryOptimizationSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No battery optimization screen
                // on this phone: fall through to
                // the battery saver screen, then
                // the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open battery optimization settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.battery_optimization_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openHomeSettings() {
        for (action in HomeSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No home screen settings on
                // this phone: fall through to
                // the default apps screen, then
                // the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open home screen settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.home_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDeveloperOptionsSettings() {
        for (action in DeveloperOptionsSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No developer options on
                // this phone yet: fall through
                // to the about phone screen,
                // then the general phone
                // settings, instead of
                // crashing Settings.
                Log.e(TAG, "open developer options settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.developer_options_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openAllAppsSettings() {
        for (action in AllAppsSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No all-apps list on this
                // phone: fall through to the
                // apps screen, then the
                // general phone settings,
                // instead of crashing
                // Settings.
                Log.e(TAG, "open all apps settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.all_apps_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openCallSettings() {
        for (action in CallSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No call settings screen on
                // this phone: fall through to
                // the network settings, then
                // the general phone settings,
                // instead of crashing
                // Settings.
                Log.e(TAG, "open call settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.call_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openTetheringSettings() {
        for (action in TetheringSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No tethering screen on this
                // phone: fall through to the
                // network settings, then the
                // general phone settings,
                // instead of crashing
                // Settings.
                Log.e(TAG, "open tethering settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.tethering_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openAddAccountSettings() {
        for (action in AddAccountSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No add-account screen on this
                // phone: fall through to the
                // accounts and sync settings,
                // then the general phone
                // settings, instead of crashing
                // Settings.
                Log.e(TAG, "open add account settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.add_account_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openCastSettings() {
        for (action in CastSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No cast screen on this phone:
                // fall through to the wireless
                // settings, then the general
                // phone settings, instead of
                // crashing Settings.
                Log.e(TAG, "open cast settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.cast_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openNfcSettings() {
        for (action in NfcSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No NFC screen on this phone:
                // fall through to the wireless
                // settings, then the general
                // phone settings, instead of
                // crashing Settings.
                Log.e(TAG, "open NFC settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.nfc_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openNfcPaymentSettings() {
        for (action in NfcPaymentSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No tap-to-pay screen on this
                // phone: fall through to the
                // NFC settings, then the
                // general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open NFC payment settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.nfc_payment_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openHardKeyboardSettings() {
        for (action in HardKeyboardSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No physical-keyboard screen
                // on this phone: fall through
                // to the on-screen keyboard
                // settings, then the general
                // phone settings, instead of
                // crashing Settings.
                Log.e(TAG, "open hard keyboard settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.hard_keyboard_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openNightDisplaySettings() {
        for (action in NightDisplaySettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No night-display screen on
                // this phone: fall through to
                // the display settings, then
                // the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open night display settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.night_display_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openMemoryCardSettings() {
        for (action in MemoryCardSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No memory-card screen on
                // this phone: fall through to
                // the storage settings, then
                // the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open memory card settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.memory_card_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDreamSettings() {
        for (action in DreamSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No screensaver screen on
                // this phone: fall through to
                // the display settings, then
                // the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open screensaver settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.dream_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openQuickLaunchSettings() {
        for (action in QuickLaunchSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No quick-launch screen on
                // this phone: fall through to
                // the keyboard settings, then
                // the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open quick launch settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.quick_launch_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openPhoneLockSettings() {
        for (action in PhoneLockSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No set-a-new-lock screen on
                // this phone: fall through to
                // the security settings, then
                // the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open phone lock settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.phone_lock_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openSearchSettings() {
        for (action in SearchSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No search settings screen on
                // this phone: fall through to
                // the general phone settings
                // instead of crashing Settings.
                Log.e(TAG, "open search settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.search_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openWirelessSettings() {
        for (action in WirelessSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No wireless settings screen on
                // this phone: fall through to
                // the general phone settings
                // instead of crashing Settings.
                Log.e(TAG, "open wireless settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.wireless_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openNetworkOperatorSettings() {
        for (action in NetworkOperatorSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No network operator screen on
                // this phone: fall through to the
                // wider wireless settings, then
                // the general phone settings,
                // instead of crashing Settings.
                Log.e(TAG, "open network operator settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.network_operator_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openNotificationListenerSettings() {
        for (action in NotificationListenerSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No notification access screen
                // on this phone: fall through to
                // the general phone settings
                // instead of crashing Settings.
                Log.e(TAG, "open notification access settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.notification_listener_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openOverlaySettings() {
        for (action in OverlaySettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No draw-over-apps screen on
                // this phone: fall through to
                // the general phone settings
                // instead of crashing Settings.
                Log.e(TAG, "open draw-over-apps settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.overlay_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openUsageAccessSettings() {
        for (action in UsageAccessSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No usage-access screen on this
                // phone: fall through to the
                // general phone settings instead
                // of crashing Settings.
                Log.e(TAG, "open usage access settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.usage_access_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openWriteSettings() {
        for (action in WriteSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No modify-system-settings screen
                // on this phone: fall through to
                // the general phone settings
                // instead of crashing Settings.
                Log.e(TAG, "open modify system settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.write_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDndAccessSettings() {
        for (action in DndAccessSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No Do Not Disturb access screen
                // on this phone: fall through to
                // the general phone settings
                // instead of crashing Settings.
                Log.e(TAG, "open Do Not Disturb access settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.dnd_access_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openWifiIpSettings() {
        for (action in WifiIpSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No Wi-Fi IP screen on this phone:
                // fall through to the general phone
                // settings instead of crashing Settings.
                Log.e(TAG, "open Wi-Fi IP settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.wifi_ip_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openDataSaverSettings() {
        for (action in DataSaverSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No Data Saver screen on this phone:
                // fall through to the general phone
                // settings instead of crashing Settings.
                Log.e(TAG, "open Data Saver settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.data_saver_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openPairingSettings() {
        for (action in PairingSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No pairing screen on this phone:
                // fall through to the Bluetooth
                // settings, then the general phone
                // settings, instead of crashing.
                Log.e(TAG, "open pairing settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.pairing_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openAppLanguageSettings() {
        for (action in AppLanguageSettingsLink.actions()) {
            try {
                val intent = Intent(action)
                if (AppLanguageSettingsLink.needsPackageData(action)) {
                    intent.data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
                return
            } catch (e: Exception) {
                // No app-language screen on this phone:
                // fall through to the phone language
                // settings, then the general phone
                // settings, instead of crashing.
                Log.e(TAG, "open app language settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.app_language_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openOpenByDefaultSettings() {
        for (action in OpenByDefaultSettingsLink.actions()) {
            try {
                val intent = Intent(action)
                if (OpenByDefaultSettingsLink.needsPackageData(action)) {
                    intent.data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
                return
            } catch (e: Exception) {
                // No open-by-default screen on this
                // phone: fall through to the default-apps
                // settings, then the general phone
                // settings, instead of crashing.
                Log.e(TAG, "open open-by-default settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.open_by_default_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openNotificationAssistantSettings() {
        for (action in NotificationAssistantSettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No notification assistant screen on
                // this phone: fall through to the
                // general phone settings instead of
                // crashing.
                Log.e(TAG, "open notification assistant settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.notification_assistant_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openAllFilesAccessSettings() {
        for (action in AllFilesAccessSettingsLink.actions()) {
            try {
                val intent = Intent(action)
                if (AllFilesAccessSettingsLink.needsPackageData(action)) {
                    intent.data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
                return
            } catch (e: Exception) {
                // No all-files screen on this phone:
                // fall through to the phone-wide list,
                // then the general phone settings,
                // instead of crashing.
                Log.e(TAG, "open all-files access settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.all_files_access_settings_failed, Toast.LENGTH_LONG).show()
    }

    private fun openZenModePrioritySettings() {
        for (action in ZenModePrioritySettingsLink.actions()) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // No priority screen on this phone:
                // fall through to the wider Do Not
                // Disturb settings, then the general
                // phone settings, instead of crashing.
                Log.e(TAG, "open Do Not Disturb priority settings failed: $action", e)
            }
        }
        Toast.makeText(this, R.string.zen_mode_priority_settings_failed, Toast.LENGTH_LONG).show()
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

    private fun bindPrefSwitch(
        @IdRes id: Int,
        key: String,
        label: String,
        default: Boolean = false,
        onChanged: ((Boolean) -> Unit)? = null,
    ) {
        findViewById<MaterialSwitch>(id).apply {
            contentDescription = label
            isChecked = appPrefs.getBoolean(key, default)
            setOnCheckedChangeListener { _, checked ->
                // commit(): these toggles are exactly what "Apply &
                // restart" then kills the process to apply; a queued
                // apply() write could die with it and the toggle would
                // silently revert on the fresh launch.
                appPrefs.edit().putBoolean(key, checked).commit()
                onChanged?.invoke(checked)
                Log.i(TAG, "$label -> $checked")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from the unknown-sources settings screen with a verified
        // update waiting: ask again instead of making the user re-check.
        val pending = pendingInstall ?: return
        if (SelfUpdater.canInstall(this) && pending.file.exists()) {
            pendingInstall = null
            askInstall(pending)
        }
    }

    private fun checkForUpdates() {
        if (updateBusy) return
        setUpdateBusy(true)
        updateStatus.setText(R.string.update_checking)
        UpdateChecker.checkForUpdates(appVersion) { available, latest, page, apkUrl, apkSize, error ->
            runOnUiThread { showUpdateResult(available, latest, page, apkUrl, apkSize, error) }
        }
    }

    private fun showUpdateResult(
        updateAvailable: Boolean,
        latestVersion: String,
        releaseUrl: String?,
        apkUrl: String?,
        apkSize: Long,
        errorMessage: String?
    ) {
        // The check ran on a worker thread: Back may have closed
        // Settings meanwhile, and a dialog on a finished activity
        // crashes instead of showing. Nothing is lost by dropping
        // the result -- reopening Settings re-checks on request,
        // and no download was started yet.
        if (isFinishing || isDestroyed) return
        setUpdateBusy(false)
        when {
            errorMessage != null -> updateStatus.text = "Check failed: $errorMessage"
            !updateAvailable ->
                updateStatus.text = getString(R.string.update_up_to_date) + " (v$appVersion)"
            apkUrl != null -> {
                updateStatus.text = getString(R.string.update_available, latestVersion)
                val size = if (apkSize > 0) " (${apkSize / 1024 / 1024} MB)" else ""
                val dialog = MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.update_available_title)
                    .setMessage(
                        "Version $latestVersion is available$size. Download it now? " +
                            "Nothing installs until you say so, and the download is " +
                            "checked against this app's signature first."
                    )
                    .setPositiveButton(R.string.update_download) { _, _ ->
                        downloadUpdate(apkUrl, apkSize)
                    }
                    .setNegativeButton(R.string.update_later, null)
                    .show()
                dialog.rightSoftkeyIsBack()
                // Later starts focused: downloading, opening,
                // installing or allowing installs takes a
                // deliberate move, never Center by reflex.
                dialog.focusNegativeButton()
            }
            releaseUrl != null -> {
                // Release exists but carries no APK: browser fallback.
                updateStatus.text = getString(R.string.update_available, latestVersion)
                val dialog = MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.update_available_title)
                    .setMessage("Version $latestVersion is available. Open the download page in your browser?")
                    .setPositiveButton("Open") { _, _ -> openInBrowser(releaseUrl) }
                    .setNegativeButton(R.string.update_later, null)
                    .show()
                dialog.rightSoftkeyIsBack()
                // Later starts focused: downloading, opening,
                // installing or allowing installs takes a
                // deliberate move, never Center by reflex.
                dialog.focusNegativeButton()
            }
            else ->
                updateStatus.text = getString(R.string.update_up_to_date) + " (v$appVersion)"
        }
    }

    private fun downloadUpdate(apkUrl: String, apkSize: Long) {
        if (updateBusy) return
        setUpdateBusy(true)
        updateStatus.setText(R.string.update_downloading)
        SelfUpdater.downloadAndVerify(
            this, apkUrl, apkSize,
            onProgress = { percent ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    updateStatus.text = if (percent in 0..100) {
                        getString(R.string.update_downloading_percent, percent)
                    } else {
                        getString(R.string.update_downloading)
                    }
                }
            },
            onDone = { result ->
                runOnUiThread {
                    // Back during the download: the verified APK
                    // stays in cache for the next check to sweep,
                    // but no install dialog may land on a finished
                    // activity (that crashes, it does not show).
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    setUpdateBusy(false)
                    when (result) {
                        is SelfUpdater.Result.Ok -> askInstall(result.verified)
                        is SelfUpdater.Result.Failed -> {
                            updateStatus.text = getString(R.string.update_failed, result.reason)
                            Toast.makeText(this, result.reason, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
        )
    }

    /** The ask-before-installing gate; the system installer asks again. */
    private fun askInstall(verified: SelfUpdater.Verified) {
        if (isFinishing || isDestroyed) return
        updateStatus.text = getString(R.string.update_ready, verified.versionName)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.update_ready_title)
            .setMessage(
                "FlipGPT ${verified.versionName} downloaded and its signature " +
                    "matches this app. Install it now?"
            )
            .setPositiveButton(R.string.update_install) { _, _ -> startInstall(verified) }
            .setNegativeButton(R.string.update_later, null)
            .show()
        dialog.rightSoftkeyIsBack()
        // Later starts focused: downloading, opening,
        // installing or allowing installs takes a
        // deliberate move, never Center by reflex.
        dialog.focusNegativeButton()
    }

    private fun startInstall(verified: SelfUpdater.Verified) {
        if (!SelfUpdater.canInstall(this)) {
            pendingInstall = verified
            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle(R.string.update_allow_title)
                .setMessage(
                    "Android needs your OK before FlipGPT can install its own " +
                        "update. Allow installs from FlipGPT on the next screen, " +
                        "then come back here."
                )
                .setPositiveButton(R.string.update_allow_open) { _, _ ->
                    try {
                        startActivity(SelfUpdater.unknownSourcesSettingsIntent(this))
                    } catch (e: Exception) {
                        Log.e(TAG, "unknown-sources settings failed", e)
                        Toast.makeText(this, R.string.update_allow_failed, Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton(R.string.update_later, null)
                .show()
            dialog.rightSoftkeyIsBack()
            // Later starts focused: downloading, opening,
            // installing or allowing installs takes a
            // deliberate move, never Center by reflex.
            dialog.focusNegativeButton()
            return
        }
        try {
            startActivity(SelfUpdater.installIntent(this, verified.file))
        } catch (e: Exception) {
            Log.e(TAG, "installer launch failed", e)
            updateStatus.text = getString(R.string.update_failed, e.message ?: "installer")
        }
    }

    private fun copyVersionInfo() {
        val info = try {
            packageManager.getPackageInfo(packageName, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
        @Suppress("DEPRECATION")
        val code = when {
            info == null -> 0L
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                info.longVersionCode
            else -> info.versionCode.toLong()
        }
        val text = AppInfoText.format(
            versionName = info?.versionName,
            versionCode = code,
            packageName = packageName,
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
        )
        val message = if (copyText(text)) {
            R.string.copy_version_copied
        } else {
            R.string.copy_version_failed
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun showAboutSource() {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.about_source_title)
            .setMessage(AboutNotice.dialogText())
            .setPositiveButton(R.string.about_source_copy) { _, _ ->
                val message = if (copyText(AboutNotice.copyText())) {
                    R.string.about_source_copied
                } else {
                    R.string.about_source_copy_failed
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton(R.string.about_source_close, null)
            .show()
        dialog.rightSoftkeyIsBack()
        // Close starts focused: this dialog is opened to be
        // read, so Center by reflex should leave it, not
        // copy and close before the notice is read.
        dialog.focusNegativeButton()
    }

    private val appVersion: String
        @Suppress("DEPRECATION")
        get() = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0"
        } catch (e: PackageManager.NameNotFoundException) {
            "0"
        }

}
