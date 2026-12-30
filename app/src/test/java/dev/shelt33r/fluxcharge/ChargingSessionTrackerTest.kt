package dev.shelt33r.fluxcharge

import dev.shelt33r.fluxcharge.domain.ChargeAction
import dev.shelt33r.fluxcharge.domain.ChargeDecision
import dev.shelt33r.fluxcharge.domain.PowerSource
import dev.shelt33r.fluxcharge.system.ChargingSessionTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChargingSessionTrackerTest {

    private val normal = ChargeDecision(ChargeAction.NORMAL_CHARGE, allowCharging = true, enableBypass = false, targetCurrentMa = null)
    private val thermal = ChargeDecision(ChargeAction.BYPASS_THERMAL, allowCharging = false, enableBypass = true, targetCurrentMa = null)

    @Test
    fun recordsSessionPeaksAndThermalTriggersOnUnplug() {
        val tracker = ChargingSessionTracker(minSessionDurationMs = 60_000L)
        assertNull(tracker.onTelemetry(1_000L, 40, 18.0f, 33.0f, true, PowerSource.AC, normal))
        assertNull(tracker.onTelemetry(30_000L, 45, 27.5f, 41.2f, true, PowerSource.AC, thermal))
        assertNull(tracker.onTelemetry(60_000L, 46, 12.0f, 39.5f, true, PowerSource.AC, thermal))
        assertNull(tracker.onTelemetry(120_000L, 55, 20.0f, 38.0f, true, PowerSource.AC, normal))

        val session = tracker.onTelemetry(181_000L, 60, 0f, 36.0f, false, PowerSource.NONE, normal)
        assertNotNull(session)
        assertEquals(40, session!!.startPercent)
        assertEquals(55, session.endPercent)
        assertEquals(27.5f, session.peakWatts, 0.01f)
        assertEquals(41.2f, session.peakTempC, 0.01f)
        assertEquals(1, session.thermalBypassTriggers)
        assertEquals(PowerSource.AC, session.powerSource)
        assertEquals(3L, session.durationMinutes)
    }

    @Test
    fun discardsShortCableTapsUnderMinimumDuration() {
        val tracker = ChargingSessionTracker(minSessionDurationMs = 60_000L)
        assertNull(tracker.onTelemetry(1_000L, 50, 10f, 30f, true, PowerSource.USB, normal))
        val session = tracker.onTelemetry(30_000L, 50, 0f, 30f, false, PowerSource.NONE, normal)
        assertNull(session)
    }
}
