package dev.shelt33r.fluxcharge.domain

enum class AlarmSyncPhase {
    NO_ALARM,
    TOO_FAR,
    HOLD_AT_LIMIT,
    TOP_UP_WINDOW,
    ALARM_PASSED
}

data class AlarmSyncStatus(
    val phase: AlarmSyncPhase,
    val minutesUntilAlarm: Long?,
    val topUpStartEpochMs: Long?
)

/**
 * Pure-Kotlin evaluator for Smart Alarm Sync.
 * Holds battery at the night limit (e.g. 80%) and tops up to 100% [leadMinutes]
 * (default 25 min) before `AlarmManager.getNextAlarmClock()`.
 */
object SmartAlarmEvaluator {

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 3_600_000L

    fun evaluate(
        nowEpochMs: Long,
        nextAlarmEpochMs: Long?,
        leadMinutes: Int = 25,
        maxHoldWindowHours: Int = 14
    ): AlarmSyncStatus {
        if (nextAlarmEpochMs == null || nextAlarmEpochMs <= 0L) {
            return AlarmSyncStatus(
                phase = AlarmSyncPhase.NO_ALARM,
                minutesUntilAlarm = null,
                topUpStartEpochMs = null
            )
        }

        val clampedLeadMin = leadMinutes.coerceIn(5, 120)
        val leadMs = clampedLeadMin * MINUTE_MS
        val topUpStart = nextAlarmEpochMs - leadMs
        val deltaMs = nextAlarmEpochMs - nowEpochMs

        if (deltaMs <= 0L) {
            return AlarmSyncStatus(
                phase = AlarmSyncPhase.ALARM_PASSED,
                minutesUntilAlarm = 0L,
                topUpStartEpochMs = topUpStart
            )
        }

        val minutesUntil = deltaMs / MINUTE_MS
        val phase = when {
            nowEpochMs >= topUpStart -> AlarmSyncPhase.TOP_UP_WINDOW
            deltaMs <= maxHoldWindowHours.coerceAtLeast(1) * HOUR_MS -> AlarmSyncPhase.HOLD_AT_LIMIT
            else -> AlarmSyncPhase.TOO_FAR
        }

        return AlarmSyncStatus(
            phase = phase,
            minutesUntilAlarm = minutesUntil,
            topUpStartEpochMs = topUpStart
        )
    }
}
