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
        // Bypass / input suspend nodes
        NodeSpec("input_suspend", NodeCapability.INPUT_SUSPEND, normalValue = "0", restrictValue = "1", priority = 100),
        NodeSpec("batt_slate_mode", NodeCapability.INPUT_SUSPEND, normalValue = "0", restrictValue = "1", priority = 90),

        // Charge enable/disable switch nodes
        NodeSpec("charging_enabled", NodeCapability.CHARGE_SWITCH, normalValue = "1", restrictValue = "0", priority = 100),
        NodeSpec("battery_charging_enabled", NodeCapability.CHARGE_SWITCH, normalValue = "1", restrictValue = "0", priority = 95),
        NodeSpec("charge_disable", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 85),
        NodeSpec("store_mode", NodeCapability.CHARGE_SWITCH, normalValue = "0", restrictValue = "1", priority = 80),

        // Charge control limit
        NodeSpec("charge_control_limit", NodeCapability.CHARGE_CONTROL_LIMIT, normalValue = "0", restrictValue = "1", priority = 90),

        // Current limit nodes
        NodeSpec("constant_charge_current_max", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 100),
        NodeSpec("input_current_limit", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 90),
        NodeSpec("current_max", NodeCapability.CURRENT_LIMIT, normalValue = "", restrictValue = "", priority = 70),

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
            .filter { it.startsWith("/sys/class/power_supply/") && it.length > "/sys/class/power_supply/".length }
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
        if (raw == null || raw <= 0) return null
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

    private fun supplyPreferenceScore(path: String): Int {
        val lower = path.lowercase()
        return when {
            lower.contains("/battery/") -> 100
            lower.contains("/bms/") -> 80
            lower.contains("/main/") -> 70
            lower.contains("/usb/") -> 50
            lower.contains("/ac/") -> 40
            else -> 10
        }
    }
}
