package dev.shelt33r.fluxcharge.system

import dev.shelt33r.fluxcharge.data.ChargingSessionEntry
import dev.shelt33r.fluxcharge.domain.ChargeAction
import dev.shelt33r.fluxcharge.domain.ChargeDecision
import dev.shelt33r.fluxcharge.domain.PowerSource

/**
 * Pure-RAM state machine for charging session analytics.
 * Zero timers, zero extra IPC/sysfs reads: simply consumes telemetry samples already
 * produced by ChargeController and commits a single entry when unplugged (>= 60 s).
 */
class ChargingSessionTracker(
    private val minSessionDurationMs: Long = 60_000L
) {
    private var activeStartMs: Long? = null
    private var startPercent: Int = 0
    private var endPercent: Int = 0
    private var peakWatts: Float = 0f
    private var peakTempC: Float = 0f
    private var thermalBypassTriggers: Int = 0
    private var lastWasThermalBypass: Boolean = false
    private var powerSource: PowerSource = PowerSource.NONE

    @Synchronized
    fun onTelemetry(
        nowEpochMs: Long,
        batteryPercent: Int,
        powerWatts: Float,
        temperatureC: Float,
        isPluggedIn: Boolean,
        powerSource: PowerSource,
        decision: ChargeDecision
    ): ChargingSessionEntry? {
        val isThermalBypass = decision.action == ChargeAction.BYPASS_THERMAL ||
            decision.action == ChargeAction.EMERGENCY_THERMAL

        if (isPluggedIn) {
            if (activeStartMs == null) {
                activeStartMs = nowEpochMs
                startPercent = batteryPercent
                endPercent = batteryPercent
                peakWatts = powerWatts.coerceAtLeast(0f)
                peakTempC = temperatureC
                thermalBypassTriggers = if (isThermalBypass) 1 else 0
                lastWasThermalBypass = isThermalBypass
                this.powerSource = powerSource
            } else {
                endPercent = batteryPercent
                if (powerWatts > peakWatts) peakWatts = powerWatts
                if (temperatureC > peakTempC) peakTempC = temperatureC
                if (isThermalBypass && !lastWasThermalBypass) {
                    thermalBypassTriggers++
                }
                lastWasThermalBypass = isThermalBypass
                if (powerSource != PowerSource.NONE) {
                    this.powerSource = powerSource
                }
            }
            return null
        }

        val started = activeStartMs ?: return null
        val duration = nowEpochMs - started
        val entry = if (duration >= minSessionDurationMs) {
            ChargingSessionEntry(
                startEpochMs = started,
                endEpochMs = nowEpochMs,
                startPercent = startPercent,
                endPercent = endPercent,
                peakWatts = peakWatts,
                peakTempC = peakTempC,
                thermalBypassTriggers = thermalBypassTriggers,
                powerSource = this.powerSource
            )
        } else {
            null
        }
        reset()
        return entry
    }

    @Synchronized
    fun reset() {
        activeStartMs = null
        startPercent = 0
        endPercent = 0
        peakWatts = 0f
        peakTempC = 0f
        thermalBypassTriggers = 0
        lastWasThermalBypass = false
        powerSource = PowerSource.NONE
    }
}
