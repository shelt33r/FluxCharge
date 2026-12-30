package dev.shelt33r.fluxcharge

import dev.shelt33r.fluxcharge.domain.ChargeAction
import dev.shelt33r.fluxcharge.domain.ChargePolicyConfig
import dev.shelt33r.fluxcharge.domain.ChargePolicyEngine
import dev.shelt33r.fluxcharge.domain.ChargeTelemetryInput
import dev.shelt33r.fluxcharge.domain.PowerSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargePolicyEngineTest {

    @Test
    fun unpluggedResetsToNormalCharge() {
        val decision = ChargePolicyEngine.evaluate(
            config = ChargePolicyConfig(manualBypassEnabled = true, chargeLimiterEnabled = true),
            input = ChargeTelemetryInput(
                batteryPercent = 95,
                temperatureC = 45f,
                isPluggedIn = false,
                previousAction = ChargeAction.BYPASS_MANUAL
            )
        )
        assertEquals(ChargeAction.NORMAL_CHARGE, decision.action)
        assertTrue(decision.allowCharging)
        assertFalse(decision.enableBypass)
        assertNull(decision.targetCurrentMa)
    }

    @Test
    fun chargeLimiterStopsAtLimitAndHoldsUntilHysteresis() {
        val cfg = ChargePolicyConfig(
            chargeLimiterEnabled = true,
            stopLimitPercent = 80,
            resumeHysteresisPercent = 75,
            thermalBypassEnabled = false,
            gameBypassEnabled = false
        )

        // At 79% from normal -> still charge
        val d79 = ChargePolicyEngine.evaluate(cfg, ChargeTelemetryInput(79, 30f, isPluggedIn = true))
        assertEquals(ChargeAction.NORMAL_CHARGE, d79.action)
        assertTrue(d79.allowCharging)

        // At 80% -> pause
        val d80 = ChargePolicyEngine.evaluate(cfg, ChargeTelemetryInput(80, 30f, isPluggedIn = true))
        assertEquals(ChargeAction.PAUSE_CHARGE_LIMIT, d80.action)
        assertFalse(d80.allowCharging)

        // Drop to 76% while paused -> stay paused (hysteresis!)
        val d76 = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(76, 30f, isPluggedIn = true, previousAction = ChargeAction.PAUSE_CHARGE_LIMIT)
        )
        assertEquals(ChargeAction.PAUSE_CHARGE_LIMIT, d76.action)
        assertFalse(d76.allowCharging)

        // Drop to 75% while paused -> resume charging
        val d75 = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(75, 30f, isPluggedIn = true, previousAction = ChargeAction.PAUSE_CHARGE_LIMIT)
        )
        assertEquals(ChargeAction.NORMAL_CHARGE, d75.action)
        assertTrue(d75.allowCharging)
    }

    @Test
    fun thermalBypassUsesHysteresisAndOverridesGameAndLimit() {
        val cfg = ChargePolicyConfig(
            thermalBypassEnabled = true,
            thermalBypassThresholdC = 40f,
            thermalBypassResumeC = 37.5f,
            gameBypassEnabled = true,
            gamePackages = setOf("com.game.test")
        )

        val hot = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(50, 40.5f, isPluggedIn = true, foregroundPackage = "com.game.test")
        )
        assertEquals(ChargeAction.BYPASS_THERMAL, hot.action)
        assertTrue(hot.enableBypass)

        val cooling = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(50, 38.2f, isPluggedIn = true, previousAction = ChargeAction.BYPASS_THERMAL)
        )
        assertEquals(ChargeAction.BYPASS_THERMAL, cooling.action)
        assertTrue(cooling.enableBypass)

        val cooled = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(50, 37.0f, isPluggedIn = true, previousAction = ChargeAction.BYPASS_THERMAL)
        )
        assertEquals(ChargeAction.NORMAL_CHARGE, cooled.action)
        assertFalse(cooled.enableBypass)
    }

    @Test
    fun gameBypassActivatesOnlyForListedPackage() {
        val cfg = ChargePolicyConfig(
            gameBypassEnabled = true,
            gamePackages = setOf("com.miHoYo.GenshinImpact"),
            thermalBypassEnabled = false
        )

        val inGame = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(40, 33f, isPluggedIn = true, foregroundPackage = "com.miHoYo.GenshinImpact")
        )
        assertEquals(ChargeAction.BYPASS_GAME, inGame.action)
        assertTrue(inGame.enableBypass)
        assertFalse(inGame.allowCharging)

        val otherApp = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(40, 33f, isPluggedIn = true, foregroundPackage = "com.android.settings")
        )
        assertEquals(ChargeAction.NORMAL_CHARGE, otherApp.action)
        assertFalse(otherApp.enableBypass)
    }

    @Test
    fun smartAlarmSyncHoldsOvernightAndTopsUpWithinLeadWindow() {
        val now = 1_700_000_000_000L
        val cfg = ChargePolicyConfig(
            smartAlarmSyncEnabled = true,
            alarmTopUpLeadMinutes = 25,
            alarmHoldPercent = 80,
            chargeLimiterEnabled = true,
            stopLimitPercent = 80,
            currentLimiterEnabled = true,
            maxChargeCurrentMa = 1200,
            thermalBypassEnabled = false
        )

        // 4 hours before alarm, battery at 80% -> hold
        val hold = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(
                batteryPercent = 80,
                temperatureC = 28f,
                isPluggedIn = true,
                nowEpochMs = now,
                nextAlarmEpochMs = now + 4 * 3_600_000L
            )
        )
        assertEquals(ChargeAction.ALARM_HOLD, hold.action)
        assertFalse(hold.allowCharging)

        // 20 minutes before alarm, battery at 80% -> top up to 100% with current cap
        val topUp = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(
                batteryPercent = 80,
                temperatureC = 28f,
                isPluggedIn = true,
                nowEpochMs = now,
                nextAlarmEpochMs = now + 20 * 60_000L,
                previousAction = ChargeAction.ALARM_HOLD
            )
        )
        assertEquals(ChargeAction.ALARM_TOP_UP, topUp.action)
        assertTrue(topUp.allowCharging)
        assertEquals(1200, topUp.targetCurrentMa)
    }

    @Test
    fun manualBypassHasHighestPriorityWhenPluggedIn() {
        val cfg = ChargePolicyConfig(
            manualBypassEnabled = true,
            thermalBypassEnabled = true,
            thermalBypassThresholdC = 40f,
            smartAlarmSyncEnabled = true
        )
        val decision = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(
                batteryPercent = 20,
                temperatureC = 45f,
                isPluggedIn = true,
                nowEpochMs = 100_000L,
                nextAlarmEpochMs = 100_000L + 10 * 60_000L
            )
        )
        assertEquals(ChargeAction.BYPASS_MANUAL, decision.action)
        assertTrue(decision.enableBypass)
        assertFalse(decision.allowCharging)
    }

    @Test
    fun emergencyThermalCutoffOverridesManualBypass() {
        val cfg = ChargePolicyConfig(
            manualBypassEnabled = true,
            thermalBypassEnabled = false,
            hardThermalCutoffC = 48f
        )
        val hot = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(batteryPercent = 50, temperatureC = 48.5f, isPluggedIn = true)
        )
        assertEquals(ChargeAction.EMERGENCY_THERMAL, hot.action)
        assertTrue(hot.enableBypass)
        assertFalse(hot.allowCharging)

        // Hysteresis holds until <= 44.0°C
        val stillHot = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(
                batteryPercent = 50,
                temperatureC = 45.0f,
                isPluggedIn = true,
                previousAction = ChargeAction.EMERGENCY_THERMAL
            )
        )
        assertEquals(ChargeAction.EMERGENCY_THERMAL, stillHot.action)
    }

    @Test
    fun lowBatterySafetyFloorOverridesNonHardBypassWithHysteresis() {
        val cfg = ChargePolicyConfig(
            manualBypassEnabled = true,
            bypassLowBatteryFloorEnabled = true,
            bypassLowBatteryFloorPercent = 15
        )
        val low = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(batteryPercent = 15, temperatureC = 32f, isPluggedIn = true)
        )
        assertEquals(ChargeAction.LOW_BATTERY_SAFETY, low.action)
        assertTrue(low.allowCharging)
        assertFalse(low.enableBypass)

        val recovering = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(
                batteryPercent = 18,
                temperatureC = 32f,
                isPluggedIn = true,
                previousAction = ChargeAction.LOW_BATTERY_SAFETY
            )
        )
        assertEquals(ChargeAction.LOW_BATTERY_SAFETY, recovering.action)

        val recovered = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(
                batteryPercent = 20,
                temperatureC = 32f,
                isPluggedIn = true,
                previousAction = ChargeAction.LOW_BATTERY_SAFETY
            )
        )
        assertEquals(ChargeAction.BYPASS_MANUAL, recovered.action)
    }

    @Test
    fun adaptiveSourceProfilesApplyWirelessAndUsbRules() {
        val cfg = ChargePolicyConfig(
            adaptiveSourceProfilesEnabled = true,
            currentLimiterEnabled = true,
            maxChargeCurrentMa = 2000,
            wirelessThermalThresholdC = 42f
        )

        val wirelessOk = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(
                batteryPercent = 50,
                temperatureC = 41.0f,
                isPluggedIn = true,
                powerSource = PowerSource.WIRELESS
            )
        )
        assertEquals(ChargeAction.NORMAL_CHARGE, wirelessOk.action)
        assertEquals(2000, wirelessOk.targetCurrentMa)

        val wirelessWarm = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(
                batteryPercent = 50,
                temperatureC = 42.5f,
                isPluggedIn = true,
                powerSource = PowerSource.WIRELESS
            )
        )
        assertEquals(ChargeAction.BYPASS_THERMAL, wirelessWarm.action)

        val usbNormal = ChargePolicyEngine.evaluate(
            cfg,
            ChargeTelemetryInput(
                batteryPercent = 50,
                temperatureC = 32f,
                isPluggedIn = true,
                powerSource = PowerSource.USB
            )
        )
        assertNull(usbNormal.targetCurrentMa)
    }
}
