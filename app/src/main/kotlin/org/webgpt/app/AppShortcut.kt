package org.webgpt.app

/**
 * Launcher shortcuts (pure, JVM-tested).
 *
 * FlipGPT declared no app shortcuts, so the launcher could only
 * open the app where it was left: starting a fresh chat meant
 * opening FlipGPT, waiting for the remembered chat, then finding
 * New chat in the left-softkey menu. Static shortcuts in
 * res/xml/shortcuts.xml now offer New chat and Settings straight
 * from the launcher icon (Android 7.1+, which covers the Schok;
 * older phones simply never show them). Settings needs no code —
 * its shortcut intent names SettingsActivity directly. New chat
 * arrives at MainActivity as [ACTION_NEW_CHAT]; the action string
 * here and in shortcuts.xml must stay identical, and the test
 * pins its spelling.
 *
 * Only an exact action match counts: a look-alike action from
 * another app must not be able to steer the launch, and an
 * ordinary launcher tap (ACTION_MAIN) or a ChatGPT link
 * (ACTION_VIEW) keeps its existing behaviour.
 */
internal object AppShortcut {

    /** Must match the New chat intent action in shortcuts.xml. */
    const val ACTION_NEW_CHAT = "org.flipgpt.app.action.NEW_CHAT"

    /** True only for the launcher's New chat shortcut. */
    fun isNewChat(action: String?): Boolean = action == ACTION_NEW_CHAT
}
