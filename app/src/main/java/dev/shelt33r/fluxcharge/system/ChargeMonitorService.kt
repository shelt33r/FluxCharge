package dev.shelt33r.fluxcharge.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.shelt33r.fluxcharge.FluxChargeApp
import dev.shelt33r.fluxcharge.R
import dev.shelt33r.fluxcharge.domain.ChargeAction
import dev.shelt33r.fluxcharge.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service keeping FluxCharge monitoring and enforcing charging limits
 * reliably across reboots, screen-off periods, and background process restrictions.
 */
class ChargeMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val initialStatus = getString(R.string.monitor_notif_active)
        if (!startForegroundCompat(buildNotification(initialStatus))) {
            stopSelf()
            return
        }

        val app = application as? FluxChargeApp ?: return
        if (!app.isContainerInitialized()) return

        scope.launch {
            combine(
                app.container.chargeController.activeDecision,
                app.container.chargeController.telemetry,
                app.container.preferencesRepository.settingsFlow
            ) { decision, telemetry, settings ->
                val label = when (decision.action) {
                    ChargeAction.EMERGENCY_THERMAL -> getString(R.string.action_emergency_thermal)
                    ChargeAction.BYPASS_MANUAL -> getString(R.string.action_bypass_manual)
                    ChargeAction.BYPASS_GAME -> getString(R.string.action_bypass_game)
                    ChargeAction.BYPASS_THERMAL -> getString(R.string.action_bypass_thermal)
                    ChargeAction.ALARM_HOLD -> getString(R.string.action_alarm_hold)
                    ChargeAction.PAUSE_CHARGE_LIMIT -> getString(R.string.action_pause_limit)
                    ChargeAction.LOW_BATTERY_SAFETY -> getString(R.string.action_low_battery_safety)
                    ChargeAction.ALARM_TOP_UP -> getString(R.string.action_alarm_top_up)
                    ChargeAction.NORMAL_CHARGE -> if (settings.chargeLimiterEnabled) {
                        getString(R.string.monitor_notif_limit, settings.stopLimitPercent)
                    } else {
                        getString(R.string.monitor_notif_active)
                    }
                }
                if (telemetry.levelPercent > 0) "$label • ${telemetry.levelPercent}%" else label
            }.collect { statusText ->
                runCatching {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.notify(NOTIFICATION_ID, buildNotification(statusText))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? FluxChargeApp
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                if (app != null && app.isContainerInitialized()) {
                    app.appScope.launch(Dispatchers.IO) {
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
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    } catch (t: Throwable) {
        Log.w(TAG, "startForeground failed: ${t.message}")
        false
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            REQ_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ChargeMonitorService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_action)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.monitor_notif_stop), stopPending)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.monitor_notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.monitor_notif_channel_desc)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "FluxCharge"
        private const val CHANNEL_ID = "fluxcharge_monitor_channel"
        private const val NOTIFICATION_ID = 4202
        private const val REQ_OPEN = 200
        private const val REQ_STOP = 201

        const val ACTION_START = "dev.shelt33r.fluxcharge.ACTION_START_MONITOR"
        const val ACTION_STOP = "dev.shelt33r.fluxcharge.ACTION_STOP_MONITOR"

        fun start(context: Context): Boolean {
            val appContext = context.applicationContext
            val intent = Intent(appContext, ChargeMonitorService::class.java).apply {
                action = ACTION_START
            }
            return try {
                ContextCompat.startForegroundService(appContext, intent)
                true
            } catch (t: Throwable) {
                Log.w(TAG, "startForegroundService blocked: ${t.message}")
                false
            }
        }
    }
}
