package dev.squignative.app

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Native Android Quick Settings Tile for 1-tap System-Wide EQ control
 * directly from the notification shade (Wavelet / Poweramp style).
 */
class SystemEqTileService : TileService() {
    companion object {
        fun requestRefresh(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, SystemEqTileService::class.java))
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val status = SystemEqService.status.value
        if (!status.running) {
            SystemEqService.start(this)
        } else {
            SystemEqService.toggleBypass(this)
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val status = SystemEqService.status.value
        val active = status.running && status.eqEnabled
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Squig EQ"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !status.running -> "Off"
                !status.eqEnabled -> "Bypassed"
                else -> status.activeProfile?.modeName ?: status.activeMode
            }
        }
        tile.updateTile()
    }
}
