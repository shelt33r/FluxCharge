package dev.shelt33r.fluxcharge.system

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import dev.shelt33r.fluxcharge.domain.BatteryHealthStats
import dev.shelt33r.fluxcharge.domain.DetectedNodes
import dev.shelt33r.fluxcharge.domain.KernelNode
import dev.shelt33r.fluxcharge.domain.KernelNodeParser
import dev.shelt33r.fluxcharge.domain.NodeCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Discovers supported `/sys/class/power_supply/` kernel nodes and verifies
 * writeability via Root (`libsu`) or privileged shell.
 */
class KernelNodeDetector(
    private val privilegeManager: PrivilegeManager,
    private val context: Context? = null
) {

    suspend fun detect(): DetectedNodes = withContext(Dispatchers.IO) {
        val rawListing = listSysfsFiles()
        val parsed = KernelNodeParser.parseSysfsListing(rawListing)
        if (parsed.allNodes.isEmpty()) return@withContext parsed

        val mode = privilegeManager.privilegeState.value.mode
        val canProbeWrite = mode == PrivilegeMode.ROOT

        val probed = parsed.allNodes.map { node ->
            if (node.capability == NodeCapability.BATTERY_HEALTH) {
                val value = readSysfs(node.path)
                node.copy(writable = false, currentValue = value)
            } else if (canProbeWrite) {
                probeNodeWriteability(node)
            } else {
                val value = readSysfs(node.path)
                node.copy(writable = false, currentValue = value)
            }
        }

        KernelNodeParser.rebuildWithProbedNodes(probed)
    }

    suspend fun readBatteryHealth(nodes: DetectedNodes): BatteryHealthStats = withContext(Dispatchers.IO) {
        val fullPath = nodes.chargeFullPath ?: "/sys/class/power_supply/battery/charge_full"
        val designPath = nodes.chargeFullDesignPath ?: "/sys/class/power_supply/battery/charge_full_design"
        val cyclePath = nodes.cycleCountPath ?: "/sys/class/power_supply/battery/cycle_count"

        val values = readSysfsBatch(listOf(fullPath, designPath, cyclePath))
        val fullRaw = values[fullPath]
        val designRaw = values[designPath]
        val cycleRaw = values[cyclePath]

        val apiCycleCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && context != null) {
            runCatching {
                val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val count = intent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1) ?: -1
                count.takeIf { it >= 0 }
            }.getOrNull()
        } else {
            null
        }

        KernelNodeParser.parseBatteryHealth(
            chargeFullRaw = fullRaw,
            chargeFullDesignRaw = designRaw,
            cycleCountRaw = cycleRaw,
            apiCycleCount = apiCycleCount
        )
    }

    private suspend fun listSysfsFiles(): String {
        val privResult = privilegeManager.exec(
            "for f in " +
                "/sys/class/power_supply/*/* " +
                "/sys/devices/platform/charger/* " +
                "/sys/devices/platform/mt_charger/* " +
                "/proc/mtk_battery_cmd/*; do " +
                "[ -e \"\$f\" ] && echo \"\$f\"; " +
                "done; true"
        )
        if (privResult.stdout.isNotBlank()) {
            return privResult.stdout
        }

        // Unprivileged fallback using java.io.File so UI still discovers readable nodes
        return runCatching {
            val root = File("/sys/class/power_supply")
            if (!root.exists()) return@runCatching ""
            buildString {
                root.listFiles()?.forEach { supply ->
                    supply.listFiles()?.forEach { entry ->
                        append(entry.absolutePath).append('\n')
                    }
                }
            }
        }.getOrDefault("")
    }

    private suspend fun probeNodeWriteability(node: KernelNode): KernelNode {
        val p = shellQuote(node.path)
        // Non-destructive write check: read current value and write the exact same value back.
        // Try directly first; if blocked (e.g. 0444 vendor_sysfs_*_supply), chmod 644 like ACC does.
        val script = "cur=$(cat $p 2>/dev/null | head -n 1); " +
            "if [ -n \"\$cur\" ] && { printf '%s' \"\$cur\" > $p 2>/dev/null || { chmod 644 $p 2>/dev/null && printf '%s' \"\$cur\" > $p 2>/dev/null; }; }; then " +
            "echo \"RW:\$cur\"; " +
            "else " +
            "echo \"RO:\$cur\"; " +
            "fi"
        val res = privilegeManager.exec(script)
        val line = res.stdout.lineSequence().firstOrNull { it.startsWith("RW:") || it.startsWith("RO:") }
        return if (line != null) {
            val writable = line.startsWith("RW:")
            val cur = line.substring(3).trim().takeIf { it.isNotEmpty() }
            node.copy(writable = writable, currentValue = cur)
        } else {
            node.copy(writable = false, currentValue = readSysfs(node.path))
        }
    }

    suspend fun readSysfsBatch(paths: List<String>): Map<String, String?> = withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext emptyMap()
        val result = LinkedHashMap<String, String?>(paths.size)
        val needPriv = mutableListOf<String>()
        for (path in paths.distinct()) {
            val direct = runCatching {
                val f = File(path)
                if (f.exists() && f.canRead()) f.readText().trim().takeIf { it.isNotEmpty() } else null
            }.getOrNull()
            if (direct != null) {
                result[path] = direct
            } else {
                result[path] = null
                needPriv += path
            }
        }
        if (needPriv.isNotEmpty() && privilegeManager.privilegeState.value.mode != PrivilegeMode.STANDARD) {
            val quotedPaths = needPriv.joinToString(" ") { shellQuote(it) }
            val script = "for p in $quotedPaths; do printf '%s\\t%s\\n' \"\$p\" \"\$(cat \"\$p\" 2>/dev/null | head -n 1)\"; done"
            val res = privilegeManager.exec(script)
            if (res.stdout.isNotBlank()) {
                for (line in res.stdout.lineSequence()) {
                    val tabIdx = line.indexOf('\t')
                    if (tabIdx > 0) {
                        val p = line.substring(0, tabIdx)
                        val v = line.substring(tabIdx + 1).trim().takeIf { it.isNotEmpty() }
                        if (result.containsKey(p)) {
                            result[p] = v
                        }
                    }
                }
            }
        }
        result
    }

    suspend fun readSysfs(path: String): String? = withContext(Dispatchers.IO) {
        val direct = runCatching {
            val f = File(path)
            if (f.exists() && f.canRead()) f.readText().trim().takeIf { it.isNotEmpty() } else null
        }.getOrNull()
        if (direct != null) return@withContext direct

        if (privilegeManager.privilegeState.value.mode == PrivilegeMode.STANDARD) {
            return@withContext null
        }
        val res = privilegeManager.exec("cat ${shellQuote(path)} 2>/dev/null | head -n 1")
        if (res.isSuccess) res.stdout.trim().takeIf { it.isNotEmpty() } else null
    }

    companion object {
        fun shellQuote(path: String): String = "'" + path.replace("'", "'\\''") + "'"

        /** Builds a safe root shell command that unlocks 0444 sysfs nodes (like ACC) before writing. */
        fun writeCmd(path: String, value: String): String {
            val qPath = shellQuote(path)
            val qVal = shellQuote(value)
            return "(chmod 644 $qPath 2>/dev/null; printf '%s' $qVal > $qPath)"
        }
    }
}
