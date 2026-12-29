package org.webgpt.app

/**
 * Home-screen widget decisions (pure, JVM-tested).
 *
 * Launcher shortcuts help from the app icon and the Quick
 * Settings tile helps from the shade, but a home screen that
 * supports widgets can keep FlipGPT's two starting points —
 * a fresh chat and Settings — in plain sight, with no icon
 * long-press or shade swipe first. The widget itself is just
 * two buttons; each sends the same intent its existing entry
 * point already sends (New chat reuses
 * [AppShortcut.ACTION_NEW_CHAT], so cold and warm launches
 * behave exactly as the shortcut and tile do).
 *
 * The two buttons must not share a PendingIntent identity:
 * Android matches pending intents by request code plus the
 * intent's action/data/type/class/categories, so distinct
 * request codes keep New chat and Settings from collapsing
 * into whichever was registered last. Immutability is only
 * added from Android 6 (API 23), where the flag exists;
 * older phones get update-current alone.
 */
internal object HomeWidget {

    enum class Target { NEW_CHAT, SETTINGS }

    /** Button keys named in the widget layout's click wiring. */
    const val BUTTON_NEW_CHAT = "new_chat"
    const val BUTTON_SETTINGS = "settings"

    /** Settings opens the same way its launcher shortcut does. */
    const val ACTION_SETTINGS =
        "android.intent.action.APPLICATION_PREFERENCES"

    // PendingIntent flag values, spelled out so this decision
    // stays pure and testable off-device.
    private const val FLAG_UPDATE_CURRENT = 134217728
    private const val FLAG_IMMUTABLE = 67108864

    /** Which target a widget button opens; unknown keys open none. */
    fun targetFor(button: String?): Target? = when (button) {
        BUTTON_NEW_CHAT -> Target.NEW_CHAT
        BUTTON_SETTINGS -> Target.SETTINGS
        else -> null
    }

    /** The intent action each target is launched with. */
    fun actionFor(target: Target): String = when (target) {
        Target.NEW_CHAT -> AppShortcut.ACTION_NEW_CHAT
        Target.SETTINGS -> ACTION_SETTINGS
    }

    /** Distinct PendingIntent request code per target. */
    fun requestCode(target: Target): Int = when (target) {
        Target.NEW_CHAT -> 1
        Target.SETTINGS -> 2
    }

    /** PendingIntent flags for this Android version. */
    fun pendingFlags(sdkInt: Int): Int =
        if (sdkInt >= 23) FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE
        else FLAG_UPDATE_CURRENT
}
