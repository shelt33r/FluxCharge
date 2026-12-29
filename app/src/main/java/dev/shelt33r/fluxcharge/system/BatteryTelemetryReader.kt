package dev.shelt33r.fluxcharge.system

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlin.math.abs
import kotlin.math.roundToInt

data class BatteryTelemetry(
    val levelPercent: Int = 0,
    val currentMa: Int = 0,
    val voltageMv: Int = 0,
    val powerWatts: Float = 0f,
    val temperatureC: Float = 0f,
    val isPluggedIn: Boolean = false,
    val isCharging: Boolean = false,
    val statusCode: Int = BatteryManager.BATTERY_STATUS_UNKNOWN,
    val nextAlarmEpochMs: Long? = null
)

/**
 * Pure, testable normalizer for heterogeneous Android kernel/BatteryManager units (µA/mA, µV/mV),
 * charging/discharging current sign conventions, and median + EMA spike smoothing.
 */
class TelemetryNormalizer(
    private val windowSize: Int = 5,
    private val emaAlpha: Float = 0.35f
) {
    private var isMicroAmpsScale: Boolean? = null
    private val currentWindow = ArrayDeque<Int>(windowSize)
    private var emaCurrentMa: Float? = null
    private var lastPluggedIn: Boolean? = null
    private var lastStatusCode: Int? = null

    @Synchronized
    fun normalizeVoltageMv(rawVoltage: Int): Int {
        if (rawVoltage == Int.MIN_VALUE || rawVoltage <= 0) return 0
        return if (abs(rawVoltage) > 100_000) rawVoltage / 1_000 else rawVoltage
    }

    @Synchronized
    fun normalizeCurrentMa(
        rawCurrent: Int,
        rawAverageCurrent: Int = 0,
        statusCode: Int,
        isPluggedIn: Boolean,
        isUsbPlugged: Boolean = false
    ): Int {
        val effectiveRawCurrent = when {
            rawCurrent != Int.MIN_VALUE -> rawCurrent
            rawAverageCurrent != Int.MIN_VALUE -> rawAverageCurrent
            else -> return 0
        }

        if (abs(effectiveRawCurrent) > 10_000 || (rawAverageCurrent != Int.MIN_VALUE && abs(rawAverageCurrent) > 10_000)) {
            isMicroAmpsScale = true
        } else if (isMicroAmpsScale == null && isUsbPlugged && abs(effectiveRawCurrent) > 3_000) {
            // Standard USB 2.0/3.0 PC ports cannot source/sink > 3 A; values > 3000 are µA.
            isMicroAmpsScale = true
        }

        val unitCorrectedMa = if (isMicroAmpsScale == true || abs(effectiveRawCurrent) > 10_000) {
            effectiveRawCurrent / 1_000
        } else {
            effectiveRawCurrent
        }

        val magMa = abs(unitCorrectedMa)
        return when (statusCode) {
            BatteryManager.BATTERY_STATUS_CHARGING -> magMa
            BatteryManager.BATTERY_STATUS_DISCHARGING,
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> -magMa
            BatteryManager.BATTERY_STATUS_FULL -> when {
                magMa < 50 -> 0
                isPluggedIn -> magMa
                else -> -magMa
            }
            else -> if (isPluggedIn) magMa else -magMa
        }
    }

    @Synchronized
    fun smoothSample(
        sampleCurrentMa: Int,
        statusCode: Int,
        isPluggedIn: Boolean
    ): Int {
        if (lastPluggedIn != isPluggedIn || lastStatusCode != statusCode) {
            currentWindow.clear()
            emaCurrentMa = null
            lastPluggedIn = isPluggedIn
            lastStatusCode = statusCode
        }

        if (currentWindow.size >= windowSize) {
            currentWindow.removeFirst()
        }
        currentWindow.addLast(sampleCurrentMa)

        val sorted = currentWindow.sorted()
        val median = sorted[sorted.size / 2]

        val prevEma = emaCurrentMa
        val nextEma = if (prevEma == null) {
            median.toFloat()
        } else {
            emaAlpha * median + (1f - emaAlpha) * prevEma
        }
        emaCurrentMa = nextEma
        return nextEma.roundToInt()
    }

    fun computePowerWatts(voltageMv: Int, currentMa: Int): Float {
        return abs((voltageMv / 1000f) * (currentMa / 1000f))
    }

    @Synchronized
    fun reset() {
        isMicroAmpsScale = null
        currentWindow.clear()
        emaCurrentMa = null
        lastPluggedIn = null
        lastStatusCode = null
    }
}

class BatteryTelemetryReader(private val context: Context) {

    private val batteryManager: BatteryManager? =
        context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

    private val alarmManager: AlarmManager? =
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private val normalizer = TelemetryNormalizer()

    @Synchronized
    fun read(): BatteryTelemetry {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val levelRaw = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scaleRaw = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val levelPercent = if (levelRaw >= 0 && scaleRaw > 0) {
            ((levelRaw * 100f) / scaleRaw).toInt().coerceIn(0, 100)
        } else {
            runCatching {
                batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrNull()?.coerceIn(0, 100) ?: 0
        }

        val rawVoltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val voltageMv = normalizer.normalizeVoltageMv(rawVoltage)
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val temperatureC = tempTenths / 10f

        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isPluggedIn = plugged != 0
        val isUsbPlugged = (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0

        val statusCode = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val isCharging = statusCode == BatteryManager.BATTERY_STATUS_CHARGING ||
            statusCode == BatteryManager.BATTERY_STATUS_FULL

        val rawCurrent = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull() ?: 0
        val rawAverage = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        }.getOrNull() ?: 0

        val normalizedMa = normalizer.normalizeCurrentMa(
            rawCurrent = rawCurrent,
            rawAverageCurrent = rawAverage,
            statusCode = statusCode,
            isPluggedIn = isPluggedIn,
            isUsbPlugged = isUsbPlugged
        )
        val smoothedCurrentMa = normalizer.smoothSample(
            sampleCurrentMa = normalizedMa,
            statusCode = statusCode,
            isPluggedIn = isPluggedIn
        )
        val powerWatts = normalizer.computePowerWatts(voltageMv, smoothedCurrentMa)
        val nextAlarm = runCatching { alarmManager?.nextAlarmClock?.triggerTime }.getOrNull()

        return BatteryTelemetry(
            levelPercent = levelPercent,
            currentMa = smoothedCurrentMa,
            voltageMv = voltageMv,
            powerWatts = powerWatts,
            temperatureC = temperatureC,
            isPluggedIn = isPluggedIn,
            isCharging = isCharging,
            statusCode = statusCode,
            nextAlarmEpochMs = nextAlarm
        )
    }
}
