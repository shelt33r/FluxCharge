package dev.shelt33r.fluxcharge.domain

enum class NodeCapability {
    CHARGE_SWITCH,
    INPUT_SUSPEND,
    CURRENT_LIMIT,
    VOLTAGE_LIMIT,
    CHARGE_CONTROL_LIMIT,
    BATTERY_HEALTH
}

data class KernelNode(
    val path: String,
    val name: String,
    val capability: NodeCapability,
    val normalValue: String,
    val restrictValue: String,
    val writable: Boolean = false,
    val currentValue: String? = null
)

data class DetectedNodes(
    val switchNode: KernelNode? = null,
    val bypassNode: KernelNode? = null,
    val currentLimitNode: KernelNode? = null,
    val voltageLimitNode: KernelNode? = null,
    val controlLimitNode: KernelNode? = null,
    val chargeFullPath: String? = null,
    val chargeFullDesignPath: String? = null,
    val cycleCountPath: String? = null,
    val allNodes: List<KernelNode> = emptyList()
) {
    val hasControlNode: Boolean
        get() = switchNode != null || bypassNode != null || controlLimitNode != null ||
            currentLimitNode != null || voltageLimitNode != null

    val writableControlNodes: List<KernelNode>
        get() = allNodes.filter {
            it.capability != NodeCapability.BATTERY_HEALTH && it.writable
        }

    val writableSwitchNodes: List<KernelNode>
        get() = allNodes
            .filter {
                it.writable && (
                    it.capability == NodeCapability.INPUT_SUSPEND ||
                        it.capability == NodeCapability.CHARGE_SWITCH ||
                        it.capability == NodeCapability.CHARGE_CONTROL_LIMIT
                    )
            }
            .sortedBy {
                when (it.capability) {
                    NodeCapability.INPUT_SUSPEND -> 0
                    NodeCapability.CHARGE_SWITCH -> 1
                    NodeCapability.CHARGE_CONTROL_LIMIT -> 2
                    else -> 3
                }
            }

    val writableCurrentLimitNodes: List<KernelNode>
        get() = allNodes.filter {
            it.writable && it.capability == NodeCapability.CURRENT_LIMIT
        }
}

data class BatteryHealthStats(
    val chargeFullMah: Int?,
    val chargeFullDesignMah: Int?,
    val healthPercent: Float?,
    val cycleCount: Int?
) {
    val wearPercent: Float?
        get() = healthPercent?.let { (100f - it).coerceAtLeast(0f) }
}
