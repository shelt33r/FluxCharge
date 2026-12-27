package dev.shelt33r.fluxcharge.system

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.shelt33r.fluxcharge.FluxChargeApp
import dev.shelt33r.fluxcharge.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Quick Settings tile: "FluxCharge Bypass".
 * Toggles manual Bypass Charging state and immediately applies policy to kernel nodes.
 */
class QuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val app = application as? FluxChargeApp ?: return
        app.appScope.launch {
            val active = app.container.preferencesRepository.settingsFlow.first().manualBypassEnabled
            updateTileUi(active)
        }
    }

    override fun onClick() {
        super.onClick()
        val app = application as? FluxChargeApp ?: return
        app.appScope.launch {
            val repo = app.container.preferencesRepository
            val next = !repo.settingsFlow.first().manualBypassEnabled
            repo.setManualBypassEnabled(next)
            updateTileUi(next)
            app.container.chargeController.evaluateAndApplyNow(forceWrite = true)
        }
    }

    private fun updateTileUi(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                if (active) R.string.tile_state_on else R.string.tile_state_off
            )
        }
        tile.updateTile()
    }
}
