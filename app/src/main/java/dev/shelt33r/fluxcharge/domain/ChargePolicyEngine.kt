package dev.shelt33r.fluxcharge.domain

enum class ChargeAction {
    NORMAL_CHARGE,
    PAUSE_CHARGE_LIMIT,
    BYPASS_MANUAL,
    BYPASS_GAME,
    BYPASS_THERMAL,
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
    val previousAction: ChargeAction = ChargeAction.NORMAL_CHARGE
)

data class ChargeDecision(
    val action: ChargeAction,
    val allowCharging: Boolean,
    val enableBypass: Boolean,
    val targetCurrentMa: Int?
)

/**
 * Pure-Kotlin state machine for FluxCharge power policies:
 * Manual Bypass > Thermal Bypass (with hysteresis) > Game Bypass >
 * Smart Alarm Sync (hold at limit / top-up window) > Charge Limiter (with hysteresis) >
 * Current Limiter.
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

        if (config.manualBypassEnabled) {
            return ChargeDecision(
                action = ChargeAction.BYPASS_MANUAL,
                allowCharging = false,
                enableBypass = true,
                targetCurrentMa = null
            )
        }

        if (config.thermalBypassEnabled) {
            val triggerThermal = input.temperatureC >= config.thermalBypassThresholdC
            val holdThermal = input.previousAction == ChargeAction.BYPASS_THERMAL &&
                input.temperatureC > config.thermalBypassResumeC
            if (triggerThermal || holdThermal) {
                return ChargeDecision(
                    action = ChargeAction.BYPASS_THERMAL,
                    allowCharging = false,
                    enableBypass = true,
                    targetCurrentMa = null
                )
            }
        }

        if (config.gameBypassEnabled &&
            !input.foregroundPackage.isNullOrBlank() &&
            input.foregroundPackage in config.gamePackages
        ) {
            return ChargeDecision(
                action = ChargeAction.BYPASS_GAME,
                allowCharging = false,
                enableBypass = true,
                targetCurrentMa = null
            )
        }

        val currentLimitOrNull = if (config.currentLimiterEnabled) {
            config.maxChargeCurrentMa.coerceIn(100, 12_000)
        } else {
            null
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
                        targetCurrentMa = currentLimitOrNull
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
                            targetCurrentMa = currentLimitOrNull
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
            targetCurrentMa = currentLimitOrNull
        )
    }
}
