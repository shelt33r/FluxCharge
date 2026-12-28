package dev.shelt33r.fluxcharge.system

import android.content.Context
import dev.shelt33r.fluxcharge.data.CycleHistoryEntry
import dev.shelt33r.fluxcharge.data.FluxChargePreferencesRepository
import dev.shelt33r.fluxcharge.data.FluxChargeSettings
import dev.shelt33r.fluxcharge.domain.AlarmSyncPhase
import dev.shelt33r.fluxcharge.domain.AlarmSyncStatus
import dev.shelt33r.fluxcharge.domain.BatteryHealthStats
import dev.shelt33r.fluxcharge.domain.ChargeAction
import dev.shelt33r.fluxcharge.domain.ChargeDecision
import dev.shelt33r.fluxcharge.domain.ChargePolicyEngine
import dev.shelt33r.fluxcharge.domain.ChargeTelemetryInput
import dev.shelt33r.fluxcharge.domain.DetectedNodes
import dev.shelt33r.fluxcharge.domain.KernelNodeParser
import dev.shelt33r.fluxcharge.domain.SmartAlarmEvaluator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Coordinates battery telemetry polling, kernel node detection, policy evaluation
 * (Charge Limiter, Bypass Charging, Current Limiter, Smart Alarm Sync), and
 * the Safety Watchdog emergency reset.
 */
class ChargeController(
    context: Context,
    private val preferencesRepository: FluxChargePreferencesRepository,
    private val privilegeManager: PrivilegeManager,
    private val foregroundAppTracker: ForegroundAppTracker,
    private val scope: CoroutineScope
) {
    val nodeDetector = KernelNodeDetector(privilegeManager, context)
    private val telemetryReader = BatteryTelemetryReader(context)
    private val applyMutex = Mutex()

    private val _telemetry = MutableStateFlow(BatteryTelemetry())
    val telemetry: StateFlow<BatteryTelemetry> = _telemetry.asStateFlow()

    private val _detectedNodes = MutableStateFlow(DetectedNodes())
    val detectedNodes: StateFlow<DetectedNodes> = _detectedNodes.asStateFlow()

    private val _healthStats = MutableStateFlow(BatteryHealthStats(null, null, null, null))
    val healthStats: StateFlow<BatteryHealthStats> = _healthStats.asStateFlow()

    private val _activeDecision = MutableStateFlow(
        ChargeDecision(
            action = ChargeAction.NORMAL_CHARGE,
            allowCharging = true,
            enableBypass = false,
            targetCurrentMa = null
        )
    )
    val activeDecision: StateFlow<ChargeDecision> = _activeDecision.asStateFlow()

    private val _alarmSyncStatus = MutableStateFlow(
        AlarmSyncStatus(AlarmSyncPhase.NO_ALARM, null, null)
    )
    val alarmSyncStatus: StateFlow<AlarmSyncStatus> = _alarmSyncStatus.asStateFlow()

    private val _lastControlLog = MutableStateFlow("")
    val lastControlLog: StateFlow<String> = _lastControlLog.asStateFlow()

    private val _isScanningNodes = MutableStateFlow(false)
    val isScanningNodes: StateFlow<Boolean> = _isScanningNodes.asStateFlow()

    @Volatile
    private var savedOriginalCurrentLimitRaw: String? = null
    @Volatile
    private var lastAppliedDecision: ChargeDecision? = null
    private var pollingJob: Job? = null

    init {
        scope.launch {
            foregroundAppTracker.foregroundPackage.collect {
                try {
                    evaluateAndApplyNow(forceWrite = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun startMonitoring() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch(Dispatchers.IO) {
            if (_detectedNodes.value.allNodes.isEmpty()) {
                runCatching { scanNodesAndHealth() }
            }
            while (isActive) {
                try {
                    evaluateAndApplyNow(forceWrite = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
                delay(TELEMETRY_INTERVAL_MS)
            }
        }
    }

    suspend fun scanNodesAndHealth() = withContext(Dispatchers.IO) {
        if (_isScanningNodes.value) return@withContext
        _isScanningNodes.value = true
        try {
            val nodes = nodeDetector.detect()
            _detectedNodes.value = nodes
            val health = nodeDetector.readBatteryHealth(nodes)
            _healthStats.value = health
            _lastControlLog.value = "Detected ${nodes.allNodes.size} nodes (${nodes.writableControlNodes.size} writable)"
        } finally {
            _isScanningNodes.value = false
        }
    }

    suspend fun refreshHealthStats(): BatteryHealthStats = withContext(Dispatchers.IO) {
        val nodes = _detectedNodes.value
        val stats = nodeDetector.readBatteryHealth(nodes)
        _healthStats.value = stats
        stats
    }

    suspend fun captureHealthSnapshot(): CycleHistoryEntry {
        val stats = refreshHealthStats()
        val tel = telemetryReader.read()
        _telemetry.value = tel
        val entry = CycleHistoryEntry(
            timestampMs = System.currentTimeMillis(),
            cycleCount = stats.cycleCount,
            healthPercent = stats.healthPercent,
            chargeFullMah = stats.chargeFullMah,
            peakTempC = tel.temperatureC
        )
        preferencesRepository.appendCycleHistory(entry)
        return entry
    }

    suspend fun evaluateAndApplyNow(forceWrite: Boolean = true): ChargeDecision = withContext(Dispatchers.IO) {
        val settings = preferencesRepository.settingsFlow.first()
        val tel = telemetryReader.read()
        _telemetry.value = tel

        val alarmStatus = SmartAlarmEvaluator.evaluate(
            nowEpochMs = System.currentTimeMillis(),
            nextAlarmEpochMs = tel.nextAlarmEpochMs,
            leadMinutes = settings.alarmTopUpLeadMinutes
        )
        _alarmSyncStatus.value = alarmStatus

        val decision = ChargePolicyEngine.evaluate(
            config = settings.toPolicyConfig(),
            input = ChargeTelemetryInput(
                batteryPercent = tel.levelPercent,
                temperatureC = tel.temperatureC,
                isPluggedIn = tel.isPluggedIn,
                foregroundPackage = foregroundAppTracker.foregroundPackage.value,
                nowEpochMs = System.currentTimeMillis(),
                nextAlarmEpochMs = tel.nextAlarmEpochMs,
                previousAction = _activeDecision.value.action
            )
        )
        _activeDecision.value = decision

        if (forceWrite || decision != lastAppliedDecision) {
            applyDecisionToKernel(decision, settings)
        }
        decision
    }

    private suspend fun applyDecisionToKernel(
        decision: ChargeDecision,
        settings: FluxChargeSettings
    ) = applyMutex.withLock {
        if (privilegeManager.privilegeState.value.mode == PrivilegeMode.STANDARD) {
            lastAppliedDecision = decision
            return@withLock
        }

        val nodes = _detectedNodes.value
        val commands = mutableListOf<String>()

        if (decision.enableBypass) {
            nodes.bypassNode?.takeIf { it.writable }?.let { node ->
                commands += "printf '%s' ${KernelNodeDetector.shellQuote(node.restrictValue)} > ${KernelNodeDetector.shellQuote(node.path)}"
            } ?: nodes.switchNode?.takeIf { it.writable }?.let { node ->
                commands += "printf '%s' ${KernelNodeDetector.shellQuote(node.restrictValue)} > ${KernelNodeDetector.shellQuote(node.path)}"
            }
        } else if (!decision.allowCharging) {
            nodes.switchNode?.takeIf { it.writable }?.let { node ->
                commands += "printf '%s' ${KernelNodeDetector.shellQuote(node.restrictValue)} > ${KernelNodeDetector.shellQuote(node.path)}"
            } ?: nodes.bypassNode?.takeIf { it.writable }?.let { node ->
                commands += "printf '%s' ${KernelNodeDetector.shellQuote(node.restrictValue)} > ${KernelNodeDetector.shellQuote(node.path)}"
            }
            nodes.controlLimitNode?.takeIf { it.writable }?.let { node ->
                commands += "printf '%s' ${KernelNodeDetector.shellQuote(node.restrictValue)} > ${KernelNodeDetector.shellQuote(node.path)}"
            }
        } else {
            nodes.bypassNode?.takeIf { it.writable }?.let { node ->
                commands += "printf '%s' ${KernelNodeDetector.shellQuote(node.normalValue)} > ${KernelNodeDetector.shellQuote(node.path)}"
            }
            nodes.switchNode?.takeIf { it.writable }?.let { node ->
                commands += "printf '%s' ${KernelNodeDetector.shellQuote(node.normalValue)} > ${KernelNodeDetector.shellQuote(node.path)}"
            }
            nodes.controlLimitNode?.takeIf { it.writable }?.let { node ->
                commands += "printf '%s' ${KernelNodeDetector.shellQuote(node.normalValue)} > ${KernelNodeDetector.shellQuote(node.path)}"
            }
        }

        // Handle current limit node
        val currentNode = nodes.currentLimitNode?.takeIf { it.writable }
        if (currentNode != null) {
            val targetMa = decision.targetCurrentMa
            if (targetMa != null && settings.currentLimiterEnabled) {
                if (savedOriginalCurrentLimitRaw == null) {
                    savedOriginalCurrentLimitRaw = currentNode.currentValue ?: nodeDetector.readSysfs(currentNode.path)
                }
                val formatted = KernelNodeParser.formatCurrentLimitForKernel(
                    limitMa = targetMa,
                    sampleRawValue = savedOriginalCurrentLimitRaw ?: currentNode.currentValue
                )
                commands += "printf '%s' ${KernelNodeDetector.shellQuote(formatted)} > ${KernelNodeDetector.shellQuote(currentNode.path)}"
            } else {
                savedOriginalCurrentLimitRaw?.let { orig ->
                    commands += "printf '%s' ${KernelNodeDetector.shellQuote(orig)} > ${KernelNodeDetector.shellQuote(currentNode.path)}"
                }
            }
        }

        if (commands.isNotEmpty()) {
            val res = privilegeManager.exec(commands.joinToString("; "))
            _lastControlLog.value = if (res.isSuccess) {
                "Applied ${decision.action.name} (${commands.size} writes)"
            } else {
                "Write failed for ${decision.action.name}: ${res.stderr.ifBlank { "exit=${res.exitCode}" }}"
            }
        }
        lastAppliedDecision = decision
    }

    /**
     * Safety Watchdog emergency reset: restores standard charging control nodes
     * under `/sys/class/power_supply/` to factory defaults.
     */
    suspend fun emergencyReset(): Boolean = withContext(Dispatchers.IO) {
        applyMutex.withLock {
            val origCurrent = savedOriginalCurrentLimitRaw
            val currentPath = _detectedNodes.value.currentLimitNode?.path

            val script = buildEmergencyResetScript(origCurrent, currentPath)
            val res = privilegeManager.exec(script)
            runCatching { preferencesRepository.setManualBypassEnabled(false) }
            runCatching { preferencesRepository.recordWatchdogReset(System.currentTimeMillis()) }
            lastAppliedDecision = null
            _activeDecision.value = ChargeDecision(
                action = ChargeAction.NORMAL_CHARGE,
                allowCharging = true,
                enableBypass = false,
                targetCurrentMa = null
            )
            _lastControlLog.value = if (res.isSuccess) {
                "Watchdog reset completed"
            } else {
                "Watchdog reset attempted (exit=${res.exitCode})"
            }
            res.isSuccess
        }
    }

    companion object {
        private const val TELEMETRY_INTERVAL_MS = 2_000L

        fun buildEmergencyResetScript(
            originalCurrentLimitRaw: String? = null,
            currentLimitNodePath: String? = null
        ): String = buildString {
            append("for d in /sys/class/power_supply/*; do ")
            append("[ -w \"\$d/charging_enabled\" ] && printf '1' > \"\$d/charging_enabled\" 2>/dev/null; ")
            append("[ -w \"\$d/battery_charging_enabled\" ] && printf '1' > \"\$d/battery_charging_enabled\" 2>/dev/null; ")
            append("[ -w \"\$d/input_suspend\" ] && printf '0' > \"\$d/input_suspend\" 2>/dev/null; ")
            append("[ -w \"\$d/batt_slate_mode\" ] && printf '0' > \"\$d/batt_slate_mode\" 2>/dev/null; ")
            append("[ -w \"\$d/store_mode\" ] && printf '0' > \"\$d/store_mode\" 2>/dev/null; ")
            append("[ -w \"\$d/charge_disable\" ] && printf '0' > \"\$d/charge_disable\" 2>/dev/null; ")
            append("[ -w \"\$d/charge_control_limit\" ] && printf '0' > \"\$d/charge_control_limit\" 2>/dev/null; ")
            append("done; ")
            if (!originalCurrentLimitRaw.isNullOrBlank() && !currentLimitNodePath.isNullOrBlank()) {
                val p = KernelNodeDetector.shellQuote(currentLimitNodePath)
                val v = KernelNodeDetector.shellQuote(originalCurrentLimitRaw)
                append("[ -w $p ] && printf '%s' $v > $p 2>/dev/null; ")
            }
            append("true")
        }
    }
}
