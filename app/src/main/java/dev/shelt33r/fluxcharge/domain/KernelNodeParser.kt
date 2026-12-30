package dev.shelt33r.fluxcharge.domain

import kotlin.math.abs

/**
 * Pure-Kotlin parser for `/sys/class/power_supply/` listings, battery health files,
 * and current-limit unit scaling.
 */
object KernelNodeParser {

    private data class NodeSpec(
        val name: String,
        val capability: NodeCapability,
        val normalValue: String,
        val restrictValue: String,
        val priority: Int
    )

    private val KNOWN_SPECS: Map<String, NodeSpec> = listOf(
        // Bypass / input suspend nodes (incl. ACC MediaTek / platform paths)
        NodeSpec("input_suspend", NodeCapability.INPUT_SUSPEND, normalValue = "0", restrictValue = "1", priority = 100),
        NodeSpec("battery_input_suspend", NodeCapability.INPUT_SUSPEND, normalValue = "0", restrictValue = "1", priority = 95),
        NodeSpec("bypass_charger", NodeCapability.INPUT_SUSPEND, normalValue = "0", restrictValue = "1", priority = 94),
        NodeSpec("batt_slate_mode", NodeCapability.INPUT_SUSPEND, normalValue = "0", restrictValue = "1", priority = 92),
        NodeSpec("charging_suspend", NodeCapability.INPUT_SUSPEND, normalValue = "0", restrictValue = "1", priority = 90),
        NodeSpec("enable_hiz_mode", NodeCapability.INPUT_SUSPEND, normalValue = "0", restrictValue = "1", priority = 88),
        NodeSpec("en_power_path", NodeCapability.INPUT_SUSPEND, normalValue = "1", restrictValue = "0", priority = 86),

        // Charge enable/disable switch nodes
        NodeSpec("charging_enabled", NodeCapability.CHARGE_SWITCH, normalValue = "1", restrictValue = "0", priority = 100),
        NodeSpec("battery_charging_enabled", NodeCapability.CHARGE_SWITCH, normalValue = "1", restrictValue = "0", priority = 96),
        NodeSpec("mmi_charging_enable", NodeCapability.CHARGE_SWITCH, normalValue = "1", restrictValue = "0", priority = 94),
        NodeSpec("op_disable_charge", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 92),
        NodeSpec("charge_enabled", NodeCapability.CHARGE_SWITCH, normalValue = "1", restrictValue = "0", priority = 90),
        NodeSpec("chg_enable", NodeCapability.CHARGE_SWITCH, normalValue = "1", restrictValue = "0", priority = 88),
        NodeSpec("charger_enabled", NodeCapability.CHARGE_SWITCH, normalValue = "1", restrictValue = "0", priority = 87),
        NodeSpec("enable_charger", NodeCapability.CHARGE_SWITCH, normalValue = "1", restrictValue = "0", priority = 86),
        NodeSpec("charge_disable", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 85),
        NodeSpec("disable_charging", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 84),
        NodeSpec("mtk_disable_charging", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 83),
        NodeSpec("restrict_chg", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 82),
        NodeSpec("smartchg_stop_charging", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 81),
        NodeSpec("store_mode", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 80),
        NodeSpec("bd_trickle_enable", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 78),
        NodeSpec("vbus_disable", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 75),
        NodeSpec("current_cmd", NodeCapability.CHARGE_SWITCH, normalValue = "0 0", restrictValue = "0 1", priority = 74),

        // Charge control limit
        NodeSpec("charge_control_limit", NodeCapability.CHARGE_CONTROL_LIMIT, normalValue = "0", restrictValue = "1", priority = 90),

        // Current limit nodes (incl. ACC / MediaTek / Qualcomm paths)
        NodeSpec("constant_charge_current_max", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 100),
        NodeSpec("constant_charge_current", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 96),
        NodeSpec("restricted_current", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 94),
        NodeSpec("restrict_cur", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 92),
        NodeSpec("input_current_limit", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 90),
        NodeSpec("input_current_max", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 88),
        NodeSpec("fast_charge_current", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 86),
        NodeSpec("thermal_input_current", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 85),
        NodeSpec("fcc_override", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 84),
        NodeSpec("batt_tune_chg_limit_cur", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 80),
        NodeSpec("chg_current_limit", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 78),
        NodeSpec("max_charge_current", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 76),
        NodeSpec("charge_current_max", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 74),
        NodeSpec("ctm_current_max", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 72),
        NodeSpec("therm_icl_limit", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 71),
        NodeSpec("current_max", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 70),

        // Voltage limit nodes (safe Li-ion ceiling in mV / µV)
        NodeSpec("constant_charge_voltage_max", NodeCapability.VOLTAGE_LIMIT, normalValue = "", restrictValue = "", priority = 100),
        NodeSpec("constant_charge_voltage", NodeCapability.VOLTAGE_LIMIT, normalValue = "", restrictValue = "", priority = 96),
        NodeSpec("battery_voltage_max", NodeCapability.VOLTAGE_LIMIT, normalValue = "", restrictValue = "", priority = 90),
        NodeSpec("voltage_max", NodeCapability.VOLTAGE_LIMIT, normalValue = "", restrictValue = "", priority = 80),

        // Battery health telemetry nodes
        NodeSpec("charge_full", NodeCapability.BATTERY_HEALTH, normalValue = "", restrictValue = "", priority = 100),
        NodeSpec("charge_full_design", NodeCapability.BATTERY_HEALTH, normalValue = "", restrictValue = "", priority = 100),
        NodeSpec("cycle_count", NodeCapability.BATTERY_HEALTH, normalValue = "", restrictValue = "", priority = 100)
    ).associateBy { it.name }

    /**
     * Parses a newline-delimited list of sysfs file paths from `/sys/class/power_supply/`.
     */
    fun parseSysfsListing(rawListing: String): DetectedNodes {
        val nodes = rawListing
            .lineSequence()
            .map { it.trim() }
            .filter {
                it.startsWith("/sys/class/power_supply/") ||
                    it.startsWith("/sys/devices/platform/charger/") ||
                    it.startsWith("/sys/devices/platform/mt_charger/") ||
                    it.startsWith("/proc/mtk_battery_cmd/")
            }
            .distinct()
            .mapNotNull { path ->
                val name = path.substringAfterLast('/')
                val spec = KNOWN_SPECS[name] ?: return@mapNotNull null
                KernelNode(
                    path = path,
                    name = spec.name,
                    capability = spec.capability,
                    normalValue = spec.normalValue,
                    restrictValue = spec.restrictValue
                )
            }
            .sortedWith(
                compareByDescending<KernelNode> { node -> supplyPreferenceScore(node.path) }
                    .thenByDescending { node -> KNOWN_SPECS[node.name]?.priority ?: 0 }
                    .thenBy { it.path }
            )
            .toList()

        return DetectedNodes(
            switchNode = nodes.firstOrNull { it.capability == NodeCapability.CHARGE_SWITCH },
            bypassNode = nodes.firstOrNull { it.capability == NodeCapability.INPUT_SUSPEND },
            currentLimitNode = nodes.firstOrNull { it.capability == NodeCapability.CURRENT_LIMIT },
            voltageLimitNode = nodes.firstOrNull { it.capability == NodeCapability.VOLTAGE_LIMIT },
            controlLimitNode = nodes.firstOrNull { it.capability == NodeCapability.CHARGE_CONTROL_LIMIT },
            chargeFullPath = nodes.firstOrNull { it.name == "charge_full" }?.path,
            chargeFullDesignPath = nodes.firstOrNull { it.name == "charge_full_design" }?.path,
            cycleCountPath = nodes.firstOrNull { it.name == "cycle_count" }?.path,
            allNodes = nodes
        )
    }

    /**
     * Re-selects primary nodes after writeability probing, preferring writable nodes first.
     */
    fun rebuildWithProbedNodes(probedNodes: List<KernelNode>): DetectedNodes {
        val sorted = probedNodes.sortedWith(
            compareByDescending<KernelNode> { it.writable }
                .thenByDescending { supplyPreferenceScore(it.path) }
                .thenByDescending { KNOWN_SPECS[it.name]?.priority ?: 0 }
                .thenBy { it.path }
        )
        return DetectedNodes(
            switchNode = sorted.firstOrNull { it.capability == NodeCapability.CHARGE_SWITCH },
            bypassNode = sorted.firstOrNull { it.capability == NodeCapability.INPUT_SUSPEND },
            currentLimitNode = sorted.firstOrNull { it.capability == NodeCapability.CURRENT_LIMIT },
            voltageLimitNode = sorted.firstOrNull { it.capability == NodeCapability.VOLTAGE_LIMIT },
            controlLimitNode = sorted.firstOrNull { it.capability == NodeCapability.CHARGE_CONTROL_LIMIT },
            chargeFullPath = sorted.firstOrNull { it.name == "charge_full" }?.path,
            chargeFullDesignPath = sorted.firstOrNull { it.name == "charge_full_design" }?.path,
            cycleCountPath = sorted.firstOrNull { it.name == "cycle_count" }?.path,
            allNodes = sorted
        )
    }

    /**
     * Converts µA/µAh values (|v| >= 100,000) to mA/mAh. Smaller values are assumed to already be in mA/mAh.
     */
    fun normalizeMicroToMilli(rawValue: String?): Int? {
        val parsed = rawValue?.trim()?.toLongOrNull() ?: return null
        val milli = if (abs(parsed) >= 100_000L) parsed / 1_000L else parsed
        return milli.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    /**
     * Validates a battery cycle count value from Android API 34+ or sysfs.
     * - Rejects non-positive and unreasonably large values (> 5,000 cycles).
     * - Converts hundredths-encoded values (e.g., 10000 -> 100) only when in 5_001..500_000.
     * - Rejects common OEM/kernel stub value `10` when battery health is already degraded (< 97%).
     */
    fun validateCycleCount(
        raw: Int?,
        healthPercent: Float?,
        fromAndroidApi: Boolean = false
    ): Int? {
        if (raw == null || raw < 0) return null
        if (raw == 0) return if (fromAndroidApi) 0 else null
        if (raw == 65_535 || raw == 65_534) return null
        val normalized = when {
            raw in 5_001..500_000 -> (raw / 100).takeIf { it in 1..5_000 } ?: return null
            raw > 500_000 -> return null
            else -> raw
        }
        if (!fromAndroidApi && normalized == 10 && healthPercent != null && healthPercent < 97f) {
            return null
        }
        return normalized
    }

    /**
     * Parses raw sysfs strings for `charge_full`, `charge_full_design`, and `cycle_count`
     * into normalized [BatteryHealthStats].
     */
    fun parseBatteryHealth(
        chargeFullRaw: String?,
        chargeFullDesignRaw: String?,
        cycleCountRaw: String?,
        apiCycleCount: Int? = null
    ): BatteryHealthStats {
        val fullMah = normalizeMicroToMilli(chargeFullRaw)?.takeIf { it > 0 }
        val designMah = normalizeMicroToMilli(chargeFullDesignRaw)?.takeIf { it > 0 }
        val healthPercent = if (fullMah != null && designMah != null && designMah > 0) {
            ((fullMah.toFloat() / designMah.toFloat()) * 100f).coerceIn(0f, 120f)
        } else {
            null
        }
        val validatedApiCycles = validateCycleCount(apiCycleCount, healthPercent, fromAndroidApi = true)
        val sysfsRawCycles = cycleCountRaw?.trim()?.toIntOrNull()
        val cycleCount = validatedApiCycles ?: validateCycleCount(sysfsRawCycles, healthPercent, fromAndroidApi = false)
        return BatteryHealthStats(
            chargeFullMah = fullMah,
            chargeFullDesignMah = designMah,
            healthPercent = healthPercent,
            cycleCount = cycleCount
        )
    }

    /**
     * Formats a requested current limit in mA for the target kernel node.
     * Defaults to µA (`limitMa * 1000`) unless [sampleRawValue] clearly indicates mA scale (`100..20000`).
     */
    fun formatCurrentLimitForKernel(limitMa: Int, sampleRawValue: String?): String {
        val clampedMa = limitMa.coerceIn(100, 12_000)
        val sample = sampleRawValue?.trim()?.toLongOrNull()?.let(::abs)
        val useMilliScale = sample != null && sample in 100L..20_000L
        return if (useMilliScale) {
            clampedMa.toString()
        } else {
            (clampedMa * 1_000L).toString()
        }
    }

    /**
     * Formats a requested max charging voltage in mV (safely clamped to 3900..4450 mV).
     * Defaults to µV (`limitMv * 1000`) unless [sampleRawValue] clearly indicates mV scale (`3000..6000`).
     */
    fun formatVoltageLimitForKernel(limitMv: Int, sampleRawValue: String?): String {
        val clampedMv = limitMv.coerceIn(3_900, 4_450)
        val sample = sampleRawValue?.trim()?.toLongOrNull()?.let(::abs)
        val useMilliScale = sample != null && sample in 3_000L..6_000L
        return if (useMilliScale) {
            clampedMv.toString()
        } else {
            (clampedMv * 1_000L).toString()
        }
    }

    /**
     * Detects the device's factory maximum charging current in mA from discovered
     * [NodeCapability.CURRENT_LIMIT] nodes, preferring [savedOriginals] so an already
     * applied user limit is never mistaken for the hardware ceiling.
     */
    fun detectMaxCurrentMa(
        nodes: DetectedNodes,
        savedOriginals: Map<String, String> = emptyMap()
    ): Int? {
        val candidates = nodes.allNodes
            .filter { it.capability == NodeCapability.CURRENT_LIMIT }
            .mapNotNull { node ->
                val raw = savedOriginals[node.path] ?: node.currentValue
                val ma = normalizeMicroToMilli(raw) ?: return@mapNotNull null
                if (ma in 500..15_000) node to ma else null
            }
        if (candidates.isEmpty()) return null
        val batteryCandidates = candidates.filter { (node, _) ->
            node.path.contains("/battery/", ignoreCase = true)
        }
        val pool = batteryCandidates.ifEmpty { candidates }
        return pool.maxOf { (_, ma) -> ma }
    }

    private fun supplyPreferenceScore(path: String): Int {
        val lower = path.lowercase()
        return when {
            lower.contains("/battery/") -> 100
            lower.contains("/bms/") -> 80
            lower.contains("/main/") -> 70
            lower.contains("/charger/") -> 60
            lower.contains("/usb/") -> 50
            lower.contains("/dc/") -> 45
            lower.contains("/ac/") -> 40
            else -> 10
        }
    }
}
