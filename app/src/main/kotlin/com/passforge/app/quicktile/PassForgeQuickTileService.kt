package com.passforge.app.quicktile

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.passforge.app.MainActivity
import com.passforge.app.PassForgeApp
import com.passforge.app.data.VaultAuthState

class PassForgeQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext as? PassForgeApp ?: return
        if (app.repository.authState.value is VaultAuthState.Unlocked) {
            app.repository.lockVault()
            refreshTileState()
        } else {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    5001,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun refreshTileState() {
        val tile = qsTile ?: return
        val unlocked = (applicationContext as? PassForgeApp)?.repository?.authState?.value is VaultAuthState.Unlocked
        tile.state = if (unlocked) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (unlocked) "Tap to lock" else "Locked • Open"
        }
        tile.updateTile()
    }
}
