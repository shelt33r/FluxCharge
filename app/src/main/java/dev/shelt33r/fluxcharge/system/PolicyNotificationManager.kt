package dev.shelt33r.fluxcharge.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.shelt33r.fluxcharge.R
import dev.shelt33r.fluxcharge.domain.ChargeAction
import dev.shelt33r.fluxcharge.domain.ChargeDecision
import dev.shelt33r.fluxcharge.ui.MainActivity

/**
 * Optional, silent status notification shown strictly when charging is restricted/bypassed
 * and the user enabled it in Settings. Automatically cancelled when charging returns to normal.
 */
class PolicyNotificationManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    private var channelCreated = false
    private var currentlyShown = false

    fun update(enabled: Boolean, decision: ChargeDecision, batteryPercent: Int) {
        val shouldShow = enabled && (!decision.allowCharging || decision.enableBypass)
        if (!shouldShow) {
            cancel()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = notificationManager ?: return
        ensureChannel(nm)

        val actionLabelRes = when (decision.action) {
            ChargeAction.EMERGENCY_THERMAL -> R.string.action_emergency_thermal
            ChargeAction.BYPASS_MANUAL -> R.string.action_bypass_manual
            ChargeAction.BYPASS_GAME -> R.string.action_bypass_game
            ChargeAction.BYPASS_THERMAL -> R.string.action_bypass_thermal
            ChargeAction.ALARM_HOLD -> R.string.action_alarm_hold
            ChargeAction.PAUSE_CHARGE_LIMIT -> R.string.action_pause_limit
            ChargeAction.LOW_BATTERY_SAFETY -> R.string.action_low_battery_safety
            ChargeAction.ALARM_TOP_UP -> R.string.action_alarm_top_up
            ChargeAction.NORMAL_CHARGE -> R.string.action_normal
        }

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            appContext,
            REQ_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val resetIntent = Intent(appContext, PolicyActionReceiver::class.java).apply {
            action = PolicyActionReceiver.ACTION_POLICY_RESET
        }
        val resetPending = PendingIntent.getBroadcast(
            appContext,
            REQ_RESET,
            resetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = "${appContext.getString(actionLabelRes)} • $batteryPercent%"
        val text = appContext.getString(R.string.notif_policy_text)

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_action)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPending)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, appContext.getString(R.string.notif_action_resume), resetPending)
            .build()

        runCatching {
            nm.notify(NOTIFICATION_ID, notification)
            currentlyShown = true
        }
    }

    fun cancel() {
        if (!currentlyShown) return
        runCatching { notificationManager?.cancel(NOTIFICATION_ID) }
        currentlyShown = false
    }

    private fun ensureChannel(nm: NotificationManager) {
        if (channelCreated) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        runCatching { nm.createNotificationChannel(channel) }
        channelCreated = true
    }

    companion object {
        private const val CHANNEL_ID = "fluxcharge_policy_status"
        private const val NOTIFICATION_ID = 4201
        private const val REQ_OPEN = 100
        private const val REQ_RESET = 101
    }
}
