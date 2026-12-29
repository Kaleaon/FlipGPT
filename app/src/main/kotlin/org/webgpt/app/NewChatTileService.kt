package org.webgpt.app

import android.annotation.TargetApi
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile: start a new chat from the shade.
 *
 * Declared in the manifest with the QS_TILE intent; Android 7+
 * (API 24+, covering the Schok) offers it in the tile picker,
 * older phones never bind this service. The tile carries no
 * state of its own — it is a button, not a toggle — so it always
 * shows inactive and a tap sends MainActivity the same New chat
 * action as the launcher shortcut, which handles both the cold
 * launch (home instead of the remembered chat) and the warm one
 * (popups/fullscreen close, remembered chat preserved).
 *
 * How the intent leaves the tile is [QuickTile]'s decision: a
 * locked phone unlocks first, and Android 14+ gets a
 * PendingIntent hand-over instead of a direct start.
 */
@TargetApi(24)
class NewChatTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        // An action, not a toggle: never show as switched on.
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            contentDescription =
                getString(R.string.quick_tile_new_chat_description)
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        when (QuickTile.route(Build.VERSION.SDK_INT, isLocked)) {
            QuickTile.Route.NONE -> Unit
            QuickTile.Route.DIRECT -> startDirect()
            QuickTile.Route.PENDING -> startPending()
            QuickTile.Route.UNLOCK_THEN_DIRECT ->
                unlockAndRun { startDirect() }
            QuickTile.Route.UNLOCK_THEN_PENDING ->
                unlockAndRun { startPending() }
        }
    }

    private fun newChatIntent(): Intent =
        Intent(this, MainActivity::class.java).apply {
            action = AppShortcut.ACTION_NEW_CHAT
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }

    @Suppress("DEPRECATION")
    private fun startDirect() {
        // The pre-Android-14 tile start; QuickTile only routes
        // here below API 34.
        startActivityAndCollapse(newChatIntent())
    }

    @TargetApi(34)
    private fun startPending() {
        val pending = PendingIntent.getActivity(
            this,
            0,
            newChatIntent(),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        startActivityAndCollapse(pending)
    }
}
