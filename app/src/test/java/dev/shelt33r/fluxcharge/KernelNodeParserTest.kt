package dev.shelt33r.fluxcharge

import dev.shelt33r.fluxcharge.domain.KernelNodeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class KernelNodeParserTest {

    @Test
    fun parseSysfsListingPrefersBatterySupplyAndMapsDefaults() {
        val listing = """
            /sys/class/power_supply/usb/input_suspend
            /sys/class/power_supply/battery/input_suspend
            /sys/class/power_supply/battery/charging_enabled
            /sys/class/power_supply/battery/charge_control_limit
            /sys/class/power_supply/battery/constant_charge_current_max
            /sys/class/power_supply/battery/charge_full
            /sys/class/power_supply/battery/charge_full_design
            /sys/class/power_supply/battery/cycle_count
            /sys/class/power_supply/battery/voltage_now
        """.trimIndent()

        val detected = KernelNodeParser.parseSysfsListing(listing)

        assertNotNull(detected.bypassNode)
        assertEquals("/sys/class/power_supply/battery/input_suspend", detected.bypassNode?.path)
        assertEquals("0", detected.bypassNode?.normalValue)
        assertEquals("1", detected.bypassNode?.restrictValue)

        assertNotNull(detected.switchNode)
        assertEquals("/sys/class/power_supply/battery/charging_enabled", detected.switchNode?.path)
        assertEquals("1", detected.switchNode?.normalValue)
        assertEquals("0", detected.switchNode?.restrictValue)

        assertEquals("/sys/class/power_supply/battery/charge_control_limit", detected.controlLimitNode?.path)
        assertEquals("/sys/class/power_supply/battery/constant_charge_current_max", detected.currentLimitNode?.path)
        assertEquals("/sys/class/power_supply/battery/charge_full", detected.chargeFullPath)
        assertEquals("/sys/class/power_supply/battery/charge_full_design", detected.chargeFullDesignPath)
        assertEquals("/sys/class/power_supply/battery/cycle_count", detected.cycleCountPath)
        assertEquals(8, detected.allNodes.size)
    }

    @Test
    fun parseSysfsListingRecognizesSamsungBattSlateMode() {
        val detected = KernelNodeParser.parseSysfsListing("/sys/class/power_supply/battery/batt_slate_mode")
        assertNotNull(detected.bypassNode)
        assertEquals("batt_slate_mode", detected.bypassNode?.name)
        assertEquals("0", detected.bypassNode?.normalValue)
        assertEquals("1", detected.bypassNode?.restrictValue)
    }

    @Test
    fun normalizeMicroToMilliHandlesBothScales() {
        assertEquals(4500, KernelNodeParser.normalizeMicroToMilli("4500000"))
        assertEquals(4500, KernelNodeParser.normalizeMicroToMilli("4500"))
        assertEquals(-1200, KernelNodeParser.normalizeMicroToMilli("-1200000"))
        assertNull(KernelNodeParser.normalizeMicroToMilli("invalid"))
        assertNull(KernelNodeParser.normalizeMicroToMilli(null))
    }

    @Test
    fun parseBatteryHealthCalculatesResidualCapacityAndWear() {
        val stats = KernelNodeParser.parseBatteryHealth(
            chargeFullRaw = "4250000",
            chargeFullDesignRaw = "5000000",
            cycleCountRaw = "312"
        )
        assertEquals(4250, stats.chargeFullMah)
        assertEquals(5000, stats.chargeFullDesignMah)
        assertEquals(85.0f, stats.healthPercent ?: -1f, 0.01f)
        assertEquals(15.0f, stats.wearPercent ?: -1f, 0.01f)
        assertEquals(312, stats.cycleCount)
    }

    @Test
    fun formatCurrentLimitForKernelRespectsUnitScale() {
        assertEquals("1000000", KernelNodeParser.formatCurrentLimitForKernel(1000, "3000000"))
        assertEquals("1000", KernelNodeParser.formatCurrentLimitForKernel(1000, "3000"))
        assertEquals("1500000", KernelNodeParser.formatCurrentLimitForKernel(1500, null))
    }

    @Test
    fun validateCycleCountRejectsJunkAndScalesHundredths() {
        assertNull(KernelNodeParser.validateCycleCount(0, 90f, fromAndroidApi = false))
        assertEquals(0, KernelNodeParser.validateCycleCount(0, 100f, fromAndroidApi = true))
        assertNull(KernelNodeParser.validateCycleCount(65_535, 90f, fromAndroidApi = false))
        assertNull(KernelNodeParser.validateCycleCount(65_534, 90f, fromAndroidApi = false))
        assertNull(KernelNodeParser.validateCycleCount(-5, 90f, fromAndroidApi = false))
        assertNull(KernelNodeParser.validateCycleCount(10, 88f, fromAndroidApi = false))
        assertEquals(10, KernelNodeParser.validateCycleCount(10, 99f, fromAndroidApi = false))
        assertEquals(10, KernelNodeParser.validateCycleCount(10, 88f, fromAndroidApi = true))
        assertEquals(250, KernelNodeParser.validateCycleCount(25_000, 90f, fromAndroidApi = false))
        assertNull(KernelNodeParser.validateCycleCount(900_000, 90f, fromAndroidApi = false))
    }

    @Test
    fun parseSysfsListingRecognizesMultiVendorNodes() {
        val listing = """
            /sys/class/power_supply/battery/mmi_charging_enable
            /sys/class/power_supply/battery/mtk_disable_charging
            /sys/class/power_supply/charger/op_disable_charge
            /sys/class/power_supply/battery/battery_input_suspend
            /sys/class/power_supply/battery/restricted_current
        """.trimIndent()

        val detected = KernelNodeParser.parseSysfsListing(listing)
        assertEquals("battery_input_suspend", detected.bypassNode?.name)
        assertEquals("mmi_charging_enable", detected.switchNode?.name)
        assertEquals("restricted_current", detected.currentLimitNode?.name)
        assertEquals(5, detected.allNodes.size)
    }

    @Test
    fun formatVoltageLimitClampsAndRespectsUnitScale() {
        assertEquals("4200000", KernelNodeParser.formatVoltageLimitForKernel(4200, "4400000"))
        assertEquals("4200", KernelNodeParser.formatVoltageLimitForKernel(4200, "4400"))
        assertEquals("3900000", KernelNodeParser.formatVoltageLimitForKernel(3000, null))
        assertEquals("4450000", KernelNodeParser.formatVoltageLimitForKernel(5000, "4400000"))
    }

    @Test
    fun detectMaxCurrentMaPrefersSavedOriginalsAndBatteryNodes() {
        val base = KernelNodeParser.parseSysfsListing(
            """
            /sys/class/power_supply/battery/constant_charge_current_max
            /sys/class/power_supply/battery/constant_charge_current
            /sys/class/power_supply/usb/current_max
            """.trimIndent()
        )
        val probed = base.allNodes.map {
            when (it.name) {
                "constant_charge_current_max" -> it.copy(writable = true, currentValue = "1500000")
                "constant_charge_current" -> it.copy(writable = true, currentValue = "1500000")
                else -> it.copy(writable = true, currentValue = "2000000")
            }
        }
        val nodes = KernelNodeParser.rebuildWithProbedNodes(probed)
        val originals = mapOf(
            "/sys/class/power_supply/battery/constant_charge_current_max" to "3000000",
            "/sys/class/power_supply/battery/constant_charge_current" to "2500000"
        )
        assertEquals(3000, KernelNodeParser.detectMaxCurrentMa(nodes, originals))
    }
}
