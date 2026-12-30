package dev.shelt33r.fluxcharge.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.shelt33r.fluxcharge.FluxChargeApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Non-exported receiver for notification action buttons so external apps cannot spoof resets.
 */
class PolicyActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_POLICY_RESET) return
        val app = context.applicationContext as? FluxChargeApp ?: return
        if (!app.isContainerInitialized()) return

        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                runCatching { app.container.chargeController.emergencyReset() }
            } finally {
                runCatching { pendingResult.finish() }
                scope.cancel()
            }
        }
    }

    companion object {
        const val ACTION_POLICY_RESET = "dev.shelt33r.fluxcharge.ACTION_POLICY_RESET"
    }
}
