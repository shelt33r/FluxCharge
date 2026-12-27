package dev.shelt33r.fluxcharge

import dev.shelt33r.fluxcharge.domain.AlarmSyncPhase
import dev.shelt33r.fluxcharge.domain.SmartAlarmEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmartAlarmEvaluatorTest {

    private val baseNow = 1_700_000_000_000L
    private val minMs = 60_000L
    private val hourMs = 3_600_000L

    @Test
    fun noAlarmReturnsNoAlarmPhase() {
        val status = SmartAlarmEvaluator.evaluate(nowEpochMs = baseNow, nextAlarmEpochMs = null)
        assertEquals(AlarmSyncPhase.NO_ALARM, status.phase)
        assertNull(status.minutesUntilAlarm)
        assertNull(status.topUpStartEpochMs)
    }

    @Test
    fun passedAlarmReturnsAlarmPassed() {
        val status = SmartAlarmEvaluator.evaluate(nowEpochMs = baseNow, nextAlarmEpochMs = baseNow - minMs)
        assertEquals(AlarmSyncPhase.ALARM_PASSED, status.phase)
        assertEquals(0L, status.minutesUntilAlarm)
    }

    @Test
    fun farFutureAlarmReturnsTooFar() {
        val status = SmartAlarmEvaluator.evaluate(
            nowEpochMs = baseNow,
            nextAlarmEpochMs = baseNow + 20 * hourMs,
            leadMinutes = 25,
            maxHoldWindowHours = 14
        )
        assertEquals(AlarmSyncPhase.TOO_FAR, status.phase)
    }

    @Test
    fun alarmInsideNightWindowBeforeLeadReturnsHoldAtLimit() {
        val alarm = baseNow + 6 * hourMs
        val status = SmartAlarmEvaluator.evaluate(nowEpochMs = baseNow, nextAlarmEpochMs = alarm, leadMinutes = 25)
        assertEquals(AlarmSyncPhase.HOLD_AT_LIMIT, status.phase)
        assertEquals(alarm - 25 * minMs, status.topUpStartEpochMs)
    }

    @Test
    fun exactTwentyFiveMinuteBoundaryEntersTopUpWindow() {
        val alarm = baseNow + 25 * minMs
        val status = SmartAlarmEvaluator.evaluate(nowEpochMs = baseNow, nextAlarmEpochMs = alarm, leadMinutes = 25)
        assertEquals(AlarmSyncPhase.TOP_UP_WINDOW, status.phase)
        assertEquals(25L, status.minutesUntilAlarm)
    }

    @Test
    fun insideTopUpWindowReturnsTopUpPhase() {
        val alarm = baseNow + 10 * minMs
        val status = SmartAlarmEvaluator.evaluate(nowEpochMs = baseNow, nextAlarmEpochMs = alarm, leadMinutes = 25)
        assertEquals(AlarmSyncPhase.TOP_UP_WINDOW, status.phase)
        assertEquals(10L, status.minutesUntilAlarm)
    }
}
