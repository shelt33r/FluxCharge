package dev.shelt33r.fluxcharge.domain

enum class PowerSource {
    NONE,
    AC,
    USB,
    WIRELESS
}

enum class ChargeAction {
    NORMAL_CHARGE,
    PAUSE_CHARGE_LIMIT,
    BYPASS_MANUAL,
    BYPASS_GAME,
    BYPASS_THERMAL,
    EMERGENCY_THERMAL,
    LOW_BATTERY_SAFETY,
    ALARM_HOLD,
    ALARM_TOP_UP
}

data class ChargePolicyConfig(
    val chargeLimiterEnabled: Boolean = true,
    val stopLimitPercent: Int = 80,
    val resumeHysteresisPercent: Int = 75,
    val manualBypassEnabled: Boolean = false,
    val gameBypassEnabled: Boolean = false,
    val gamePackages: Set<String> = emptySet(),
    val thermalBypassEnabled: Boolean = false,
    val thermalBypassThresholdC: Float = 45f,
    val thermalBypassResumeC: Float = thermalBypassThresholdC - 2.5f,
    val hardThermalCutoffC: Float = 48f,
    val bypassLowBatteryFloorEnabled: Boolean = true,
    val bypassLowBatteryFloorPercent: Int = 15,
    val adaptiveSourceProfilesEnabled: Boolean = false,
    val wirelessThermalThresholdC: Float = 42f,
    val currentLimiterEnabled: Boolean = false,
    val maxChargeCurrentMa: Int = 1000,
    val smartAlarmSyncEnabled: Boolean = false,
    val alarmTopUpLeadMinutes: Int = 25,
    val alarmHoldPercent: Int = 80
)

data class ChargeTelemetryInput(
    val batteryPercent: Int,
    val temperatureC: Float,
    val isPluggedIn: Boolean,
    val foregroundPackage: String? = null,
    val nowEpochMs: Long = 0L,
    val nextAlarmEpochMs: Long? = null,
    val previousAction: ChargeAction = ChargeAction.NORMAL_CHARGE,
    val powerSource: PowerSource = PowerSource.NONE
)

data class ChargeDecision(
    val action: ChargeAction,
    val allowCharging: Boolean,
    val enableBypass: Boolean,
    val targetCurrentMa: Int?
)

/**
 * Pure-Kotlin state machine for FluxCharge power policies:
 * Emergency Hard Thermal Cutoff (unconditional) >
 * Low-Battery Safety Floor (overrides non-hard bypasses) >
 * Manual Bypass > Thermal Bypass (with hysteresis) > Game Bypass >
 * Smart Alarm Sync (hold at limit / top-up window) > Charge Limiter (with hysteresis) >
 * Current Limiter (adjusted by adaptive PowerSource profiles when enabled).
 */
object ChargePolicyEngine {

    fun evaluate(
        config: ChargePolicyConfig,
        input: ChargeTelemetryInput
    ): ChargeDecision {
        if (!input.isPluggedIn) {
            return ChargeDecision(
                action = ChargeAction.NORMAL_CHARGE,
                allowCharging = true,
                enableBypass = false,
                targetCurrentMa = null
            )
        }

        // 1. Unconditional hard thermal safety cutoff (overrides even manual bypass)
        val hardResumeC = config.hardThermalCutoffC - 4f
        val hardTrigger = input.temperatureC >= config.hardThermalCutoffC
        val hardHold = input.previousAction == ChargeAction.EMERGENCY_THERMAL &&
            input.temperatureC > hardResumeC
        if (hardTrigger || hardHold) {
            return ChargeDecision(
                action = ChargeAction.EMERGENCY_THERMAL,
                allowCharging = false,
                enableBypass = true,
                targetCurrentMa = null
            )
        }

        // 2. Adaptive power source profile (zero-overhead in-memory adjustments)
        val isWirelessAdaptive = config.adaptiveSourceProfilesEnabled && input.powerSource == PowerSource.WIRELESS
        val isUsbAdaptive = config.adaptiveSourceProfilesEnabled && input.powerSource == PowerSource.USB

        val effectiveCurrentLimitOrNull = when {
            isUsbAdaptive -> null
            config.currentLimiterEnabled -> config.maxChargeCurrentMa.coerceIn(100, 12_000)
            else -> null
        }

        val effectiveThermalEnabled = config.thermalBypassEnabled || isWirelessAdaptive
        val effectiveThermalThresholdC = if (isWirelessAdaptive) {
            minOf(config.thermalBypassThresholdC, config.wirelessThermalThresholdC)
        } else {
            config.thermalBypassThresholdC
        }
        val effectiveThermalResumeC = if (isWirelessAdaptive) {
            effectiveThermalThresholdC - 2.5f
        } else {
            config.thermalBypassResumeC
        }

        val wouldThermalBypass = if (effectiveThermalEnabled) {
            val triggerThermal = input.temperatureC >= effectiveThermalThresholdC
            val holdThermal = input.previousAction == ChargeAction.BYPASS_THERMAL &&
                input.temperatureC > effectiveThermalResumeC
            triggerThermal || holdThermal
        } else {
            false
        }

        val wouldGameBypass = config.gameBypassEnabled &&
            !input.foregroundPackage.isNullOrBlank() &&
            input.foregroundPackage in config.gamePackages

        val wantsNonHardBypass = config.manualBypassEnabled || wouldThermalBypass || wouldGameBypass

        // 3. Low-battery safety floor prevents draining to 0% during bypass
        if (config.bypassLowBatteryFloorEnabled) {
            val floor = config.bypassLowBatteryFloorPercent.coerceIn(10, 35)
            val resume = (floor + 5).coerceAtMost(50)
            val lowBatTriggered = wantsNonHardBypass && input.batteryPercent <= floor
            val lowBatHold = input.previousAction == ChargeAction.LOW_BATTERY_SAFETY &&
                input.batteryPercent < resume
            if (lowBatTriggered || lowBatHold) {
                return ChargeDecision(
                    action = ChargeAction.LOW_BATTERY_SAFETY,
                    allowCharging = true,
                    enableBypass = false,
                    targetCurrentMa = effectiveCurrentLimitOrNull
                )
            }
        }

        if (config.manualBypassEnabled) {
            return ChargeDecision(
                action = ChargeAction.BYPASS_MANUAL,
                allowCharging = false,
                enableBypass = true,
                targetCurrentMa = null
            )
        }

        if (wouldThermalBypass) {
            return ChargeDecision(
                action = ChargeAction.BYPASS_THERMAL,
                allowCharging = false,
                enableBypass = true,
                targetCurrentMa = null
            )
        }

        if (wouldGameBypass) {
            return ChargeDecision(
                action = ChargeAction.BYPASS_GAME,
                allowCharging = false,
                enableBypass = true,
                targetCurrentMa = null
            )
        }

        if (config.smartAlarmSyncEnabled) {
            val alarmStatus = SmartAlarmEvaluator.evaluate(
                nowEpochMs = input.nowEpochMs,
                nextAlarmEpochMs = input.nextAlarmEpochMs,
                leadMinutes = config.alarmTopUpLeadMinutes
            )
            when (alarmStatus.phase) {
                AlarmSyncPhase.TOP_UP_WINDOW -> {
                    return ChargeDecision(
                        action = ChargeAction.ALARM_TOP_UP,
                        allowCharging = true,
                        enableBypass = false,
                        targetCurrentMa = effectiveCurrentLimitOrNull
                    )
                }
                AlarmSyncPhase.HOLD_AT_LIMIT -> {
                    val holdPercent = config.alarmHoldPercent.coerceIn(40, 95)
                    val holdResume = (holdPercent - 5).coerceAtLeast(10)
                    val shouldHold = input.batteryPercent >= holdPercent ||
                        (input.previousAction == ChargeAction.ALARM_HOLD && input.batteryPercent > holdResume)
                    return if (shouldHold) {
                        ChargeDecision(
                            action = ChargeAction.ALARM_HOLD,
                            allowCharging = false,
                            enableBypass = false,
                            targetCurrentMa = null
                        )
                    } else {
                        ChargeDecision(
                            action = ChargeAction.NORMAL_CHARGE,
                            allowCharging = true,
                            enableBypass = false,
                            targetCurrentMa = effectiveCurrentLimitOrNull
                        )
                    }
                }
                AlarmSyncPhase.NO_ALARM,
                AlarmSyncPhase.TOO_FAR,
                AlarmSyncPhase.ALARM_PASSED -> Unit
            }
        }

        if (config.chargeLimiterEnabled) {
            val stopLimit = config.stopLimitPercent.coerceIn(30, 100)
            val effectiveResume = config.resumeHysteresisPercent.coerceIn(10, (stopLimit - 1).coerceAtLeast(10))
            val shouldPause = input.batteryPercent >= stopLimit ||
                (input.previousAction == ChargeAction.PAUSE_CHARGE_LIMIT && input.batteryPercent > effectiveResume)
            if (shouldPause) {
                return ChargeDecision(
                    action = ChargeAction.PAUSE_CHARGE_LIMIT,
                    allowCharging = false,
                    enableBypass = false,
                    targetCurrentMa = null
                )
            }
        }

        return ChargeDecision(
            action = ChargeAction.NORMAL_CHARGE,
            allowCharging = true,
            enableBypass = false,
            targetCurrentMa = effectiveCurrentLimitOrNull
        )
    }
}
