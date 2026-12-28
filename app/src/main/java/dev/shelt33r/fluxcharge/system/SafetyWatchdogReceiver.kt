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
 * (`charging_enabled = 1`, `input_suspend = 0`, etc.) on boot, shutdown,
 * and package replacement so the device can never stay stuck in a paused state.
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
                    if (app != null && app.isContainerInitialized()) {
                        app.container.chargeController.emergencyReset()
                    } else {
                        // Direct fallback via libsu if the process was started purely for this broadcast
                        val script = ChargeController.buildEmergencyResetScript()
                        Shell.cmd(script).exec()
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
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_SHUTDOWN,
            "android.intent.action.QUICKBOOT_POWEROFF",
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
    }
}
