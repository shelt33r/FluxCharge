package dev.shelt33r.fluxcharge

import android.os.BatteryManager
import dev.shelt33r.fluxcharge.system.TelemetryNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryNormalizerTest {

    @Test
    fun normalizesMicroAndMilliUnitsCorrectly() {
        val normalizer = TelemetryNormalizer()
        assertEquals(4200, normalizer.normalizeVoltageMv(4_200_000))
        assertEquals(4200, normalizer.normalizeVoltageMv(4200))

        // First reading is 500_000 uA -> detects uA scale, charging forces positive sign
        val firstMa = normalizer.normalizeCurrentMa(
            rawCurrent = -500_000,
            statusCode = BatteryManager.BATTERY_STATUS_CHARGING,
            isPluggedIn = true,
            isUsbPlugged = true
        )
        assertEquals(500, firstMa)

        // Subsequent small reading (10_000 uA) stays on sticky uA scale -> 10 mA, NOT 10_000 mA (40 W spike)
        val trickleMa = normalizer.normalizeCurrentMa(
            rawCurrent = 10_000,
            statusCode = BatteryManager.BATTERY_STATUS_CHARGING,
            isPluggedIn = true,
            isUsbPlugged = true
        )
        assertEquals(10, trickleMa)
        val watts = normalizer.computePowerWatts(4000, trickleMa)
        assertTrue("Expected < 1 W, got $watts", watts < 1f)
    }

    @Test
    fun usbHighValueWithoutPriorScaleTreatsAsMicroAmps() {
        val normalizer = TelemetryNormalizer()
        val ma = normalizer.normalizeCurrentMa(
            rawCurrent = 5_000,
            statusCode = BatteryManager.BATTERY_STATUS_CHARGING,
            isPluggedIn = true,
            isUsbPlugged = true
        )
        assertEquals(5, ma)
    }

    @Test
    fun smoothingRejectsSingleOutlierAndResetsOnUnplug() {
        val normalizer = TelemetryNormalizer(windowSize = 5, emaAlpha = 0.5f)
        val s1 = normalizer.smoothSample(500, BatteryManager.BATTERY_STATUS_CHARGING, true)
        val s2 = normalizer.smoothSample(520, BatteryManager.BATTERY_STATUS_CHARGING, true)
        val s3 = normalizer.smoothSample(5000, BatteryManager.BATTERY_STATUS_CHARGING, true) // outlier
        assertEquals(500, s1)
        assertTrue("Expected outlier damped, got $s3 (prev $s2)", s3 < 1000)

        val afterUnplug = normalizer.smoothSample(-300, BatteryManager.BATTERY_STATUS_DISCHARGING, false)
        assertEquals(-300, afterUnplug)
    }

    @Test
    fun fallbackToAverageCurrentWhenInstantIsUnavailable() {
        val normalizer = TelemetryNormalizer()
        val ma = normalizer.normalizeCurrentMa(
            rawCurrent = Int.MIN_VALUE,
            rawAverageCurrent = 600_000,
            statusCode = BatteryManager.BATTERY_STATUS_CHARGING,
            isPluggedIn = true,
            isUsbPlugged = true
        )
        assertEquals(600, ma)
    }

    @Test
    fun rejectsOutOfRangeVoltageMv() {
        val normalizer = TelemetryNormalizer()
        assertEquals(0, normalizer.normalizeVoltageMv(500))
        assertEquals(0, normalizer.normalizeVoltageMv(25_000))
        assertEquals(4350, normalizer.normalizeVoltageMv(4_350_000))
    }

    @Test
    fun scaleTransitionClearsPollutedSmoothingBuffer() {
        val normalizer = TelemetryNormalizer(windowSize = 5, emaAlpha = 0.5f)
        // Initial small reading on AC interpreted as 5000 mA before µA scale is known
        val badFirst = normalizer.normalizeCurrentMa(
            rawCurrent = 5_000,
            statusCode = BatteryManager.BATTERY_STATUS_CHARGING,
            isPluggedIn = true,
            isUsbPlugged = false
        )
        assertEquals(5_000, badFirst)
        normalizer.smoothSample(badFirst, BatteryManager.BATTERY_STATUS_CHARGING, true)

        // Later high value reveals µA scale and clears buffer
        val corrected = normalizer.normalizeCurrentMa(
            rawCurrent = 1_500_000,
            statusCode = BatteryManager.BATTERY_STATUS_CHARGING,
            isPluggedIn = true,
            isUsbPlugged = false
        )
        assertEquals(1_500, corrected)
        val smoothed = normalizer.smoothSample(corrected, BatteryManager.BATTERY_STATUS_CHARGING, true)
        assertEquals(1_500, smoothed)
    }

    @Test
    fun calibratedPolarityPreservesNetDischargeWhileUsbPlugged() {
        val normalizer = TelemetryNormalizer()
        // Calibrate on discharging: kernel reports negative for discharge
        val disch = normalizer.normalizeCurrentMa(
            rawCurrent = -400_000,
            statusCode = BatteryManager.BATTERY_STATUS_DISCHARGING,
            isPluggedIn = false
        )
        assertEquals(-400, disch)

        // Heavy load on weak USB PC: status is CHARGING, but real current is negative (-150 mA)
        val netUsb = normalizer.normalizeCurrentMa(
            rawCurrent = -150_000,
            statusCode = BatteryManager.BATTERY_STATUS_CHARGING,
            isPluggedIn = true,
            isUsbPlugged = true
        )
        assertEquals(-150, netUsb)
    }
}
