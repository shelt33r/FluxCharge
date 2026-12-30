package dev.shelt33r.fluxcharge.system

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.shelt33r.fluxcharge.FluxChargeApp
import dev.shelt33r.fluxcharge.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Quick Settings tile: "FluxCharge Bypass".
 * Toggles manual Bypass Charging state when Root + writable control nodes are available,
 * and stays synchronized with in-app / watchdog state changes.
 */
class QuickSettingsTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        val app = application as? FluxChargeApp ?: return
        if (!app.isContainerInitialized()) return
        tileScope.launch {
            runCatching {
                val canControl = canControlCharging(app)
                val active = app.container.preferencesRepository.settingsFlow.first().manualBypassEnabled
                updateTileUi(active = active, available = canControl)
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val app = application as? FluxChargeApp ?: return
        if (!app.isContainerInitialized()) return
        tileScope.launch {
            runCatching {
                if (!canControlCharging(app)) {
                    updateTileUi(active = false, available = false)
                    return@runCatching
                }
                val repo = app.container.preferencesRepository
                val next = !repo.settingsFlow.first().manualBypassEnabled
                repo.setManualBypassEnabled(next)
                updateTileUi(active = next, available = true)
                app.container.chargeController.evaluateAndApplyNow(forceWrite = true)
            }
        }
    }

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }

    private fun canControlCharging(app: FluxChargeApp): Boolean {
        val isRoot = app.container.privilegeManager.privilegeState.value.mode == PrivilegeMode.ROOT
        val hasWritable = app.container.chargeController.detectedNodes.value.writableSwitchNodes.isNotEmpty()
        return isRoot && hasWritable
    }

    private fun updateTileUi(active: Boolean, available: Boolean) {
        runCatching {
            val tile = qsTile ?: return
            tile.state = when {
                !available -> Tile.STATE_UNAVAILABLE
                active -> Tile.STATE_ACTIVE
                else -> Tile.STATE_INACTIVE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = applicationContext.getString(
                    when {
                        !available -> R.string.tile_state_unavailable
                        active -> R.string.tile_state_on
                        else -> R.string.tile_state_off
                    }
                )
            }
            tile.updateTile()
        }
    }

    companion object {
        fun requestSync(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, QuickSettingsTileService::class.java)
                )
            }
        }
    }
}
