package dev.shelt33r.fluxcharge.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.topjohnwu.superuser.Shell
import dev.shelt33r.fluxcharge.FluxChargeApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Safety Watchdog receiver.
 * Guarantees kernel charging nodes are reset to factory defaults
 * (`charging_enabled = 1`, `input_suspend = 0`, etc.) during Direct Boot
 * (`LOCKED_BOOT_COMPLETED`) and shutdown so the device can never stay stuck in a paused state.
 * Post-boot monitoring and limit restoration are handled by [BootReceiver].
 */
class SafetyWatchdogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in WATCHDOG_ACTIONS) return

        val pendingResult = goAsync()
        val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        receiverScope.launch {
            try {
                runCatching {
                    val app = context.applicationContext as? FluxChargeApp
                    val isShutdown = action == Intent.ACTION_SHUTDOWN ||
                        action == "android.intent.action.QUICKBOOT_POWEROFF"

                    if (!isShutdown && app != null && app.isContainerInitialized()) {
                        app.container.chargeController.emergencyReset()
                    } else {
                        // On shutdown (never block on applyMutex / verifyPrimaryNode) or Direct Boot / cold start:
                        // restore persisted original limits immediately via libsu.
                        val store = KernelOriginalLimitsStore(context)
                        val savedVoltage = store.loadVoltageLimit()
                        val script = ChargeController.buildEmergencyResetScript(
                            originalCurrentLimits = store.loadCurrentLimits(),
                            originalVoltageLimitRaw = savedVoltage?.second,
                            voltageLimitNodePath = savedVoltage?.first
                        )
                        Shell.cmd(script).exec()
                        store.setRestrictionActive(false)
                        if (app != null && app.isContainerInitialized()) {
                            runCatching { app.container.preferencesRepository.setManualBypassEnabled(false) }
                            runCatching { app.container.preferencesRepository.recordWatchdogReset(System.currentTimeMillis()) }
                        }
                    }
                }
            } finally {
                runCatching { pendingResult.finish() }
                receiverScope.cancel()
            }
        }
    }

    companion object {
        private val WATCHDOG_ACTIONS = setOf(
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_SHUTDOWN,
            "android.intent.action.QUICKBOOT_POWEROFF"
        )
    }
}
