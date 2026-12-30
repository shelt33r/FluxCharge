package dev.shelt33r.fluxcharge.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.shelt33r.fluxcharge.FluxChargeApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Restores FluxCharge monitoring and enforces configured charging limits automatically
 * after device reboot or app update when enabled in Settings.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in ALLOWED_ACTIONS) return

        val appContext = context.applicationContext
        val app = appContext as? FluxChargeApp ?: return
        if (!app.isContainerInitialized()) return

        val pendingResult = goAsync()
        val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        receiverScope.launch {
            try {
                val settings = runCatching {
                    app.container.preferencesRepository.settingsFlow.first()
                }.getOrNull() ?: return@launch

                if (!settings.startOnBootEnabled) {
                    // Autostart disabled: ensure device cannot remain stuck in a restricted state.
                    val store = KernelOriginalLimitsStore(appContext)
                    if (store.isRestrictionActive()) {
                        runCatching { app.container.chargeController.emergencyReset() }
                    }
                    return@launch
                }

                val startedFgs = ChargeMonitorService.start(appContext)
                // Fallback for Android 12–15 when background FGS start from BOOT_COMPLETED is denied.
                if (!startedFgs) {
                    Log.w(TAG, "Boot FGS blocked ($action), falling back to in-process monitor")
                    runCatching { app.container.privilegeManager.refreshPrivileges() }
                    if (app.container.chargeController.detectedNodes.value.allNodes.isEmpty()) {
                        runCatching { app.container.chargeController.scanNodesAndHealth() }
                    }
                    runCatching { app.container.chargeController.startMonitoring() }
                    runCatching {
                        app.container.chargeController.evaluateAndApplyNow(
                            forceWrite = true,
                            refreshTelemetry = true
                        )
                    }
                }
            } finally {
                runCatching { pendingResult.finish() }
                receiverScope.cancel()
            }
        }
    }

    private companion object {
        const val TAG = "FluxCharge"
        val ALLOWED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }
}
