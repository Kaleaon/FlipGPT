package org.webgpt.app

/**
 * Quick Settings tile launch decision (pure, JVM-tested).
 *
 * Launcher shortcuts only help from the home screen. A Quick
 * Settings tile is reachable from anywhere the shade opens, so
 * starting a fresh chat does not mean finding FlipGPT first.
 * The tile is an action, not a toggle: it always sends the same
 * New chat intent the launcher shortcut sends
 * ([AppShortcut.ACTION_NEW_CHAT]), cold or warm.
 *
 * Two platform splits decide how that intent may leave the tile:
 * Quick Settings tiles exist from Android 7 (API 24) — older
 * phones never bind the service, so the decision is "never";
 * and from Android 14 (API 34) a tile must hand the system a
 * PendingIntent instead of starting an activity itself. A locked
 * phone must unlock first either way, so a tap on the lock screen
 * cannot open the signed-in chat behind the keyguard.
 */
internal object QuickTile {

    enum class Route {
        /** No tile support on this Android version. */
        NONE,

        /** Unlock, then the legacy direct start (API 24-33). */
        UNLOCK_THEN_DIRECT,

        /** Unlock, then hand over a PendingIntent (API 34+). */
        UNLOCK_THEN_PENDING,

        /** Direct start, already unlocked (API 24-33). */
        DIRECT,

        /** PendingIntent hand-over, already unlocked (API 34+). */
        PENDING,
    }

    fun route(sdkInt: Int, locked: Boolean): Route = when {
        sdkInt < 24 -> Route.NONE
        sdkInt >= 34 ->
            if (locked) Route.UNLOCK_THEN_PENDING else Route.PENDING
        locked -> Route.UNLOCK_THEN_DIRECT
        else -> Route.DIRECT
    }
}
