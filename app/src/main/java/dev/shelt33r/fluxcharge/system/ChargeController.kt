package dev.shelt33r.fluxcharge.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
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
import dev.shelt33r.fluxcharge.domain.NodeCapability
import dev.shelt33r.fluxcharge.domain.SmartAlarmEvaluator
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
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
import kotlinx.coroutines.withTimeoutOrNull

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
    private val appContext = context.applicationContext
    val nodeDetector = KernelNodeDetector(privilegeManager, context)
    private val telemetryReader = BatteryTelemetryReader(context)
    private val applyMutex = Mutex()
    private val evaluateMutex = Mutex()
    private val wakeupChannel = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var uiVisible: Boolean = false

    private val _isVerifyingNode = MutableStateFlow(false)
    val isVerifyingNode: StateFlow<Boolean> = _isVerifyingNode.asStateFlow()

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            wakeupChannel.trySend(Unit)
        }
    }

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

    private val savedOriginalCurrentLimits = ConcurrentHashMap<String, String>()
    @Volatile
    private var savedOriginalVoltageLimitRaw: String? = null
    @Volatile
    private var lastAppliedDecision: ChargeDecision? = null
    @Volatile
    private var lastAppliedVoltageMv: Int? = null
    @Volatile
    private var lastAppliedSwitchPath: String? = null
    private var pollingJob: Job? = null

    init {
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            appContext.registerReceiver(powerReceiver, filter)
        }
        scope.launch {
            foregroundAppTracker.foregroundPackage.collect {
                try {
                    evaluateAndApplyNow(forceWrite = false, refreshTelemetry = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun setUiVisible(visible: Boolean) {
        uiVisible = visible
        if (visible) {
            wakeupChannel.trySend(Unit)
        }
    }

    fun startMonitoring() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch(Dispatchers.IO) {
            if (_detectedNodes.value.allNodes.isEmpty()) {
                runCatching { scanNodesAndHealth() }
            }
            while (isActive) {
                var isPluggedIn = false
                try {
                    evaluateAndApplyNow(forceWrite = false, refreshTelemetry = true)
                    isPluggedIn = _telemetry.value.isPluggedIn
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
                when {
                    uiVisible -> withTimeoutOrNull(TELEMETRY_INTERVAL_MS) { wakeupChannel.receive() }
                    isPluggedIn -> withTimeoutOrNull(BACKGROUND_PLUGGED_INTERVAL_MS) { wakeupChannel.receive() }
                    else -> wakeupChannel.receive() // Unplugged in background: sleep until plugged in or UI opened
                }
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

    suspend fun evaluateAndApplyNow(
        forceWrite: Boolean = true,
        refreshTelemetry: Boolean = true
    ): ChargeDecision = withContext(Dispatchers.IO) {
        evaluateMutex.withLock {
            val settings = preferencesRepository.settingsFlow.first()
            val tel = if (refreshTelemetry) {
                telemetryReader.read().also { _telemetry.value = it }
            } else {
                _telemetry.value
            }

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

            val voltageTargetMv = if (settings.voltageLimiterEnabled && tel.isPluggedIn) {
                settings.maxChargeVoltageMv.coerceIn(3_900, 4_450)
            } else {
                null
            }
            val switchChanged = settings.selectedSwitchPath != lastAppliedSwitchPath
            val voltageChanged = voltageTargetMv != lastAppliedVoltageMv
            var drifted = false
            if (!forceWrite &&
                decision == lastAppliedDecision &&
                !switchChanged &&
                !voltageChanged &&
                tel.isPluggedIn &&
                privilegeManager.privilegeState.value.mode == PrivilegeMode.ROOT
            ) {
                if (!decision.allowCharging || decision.enableBypass) {
                    val activeNode = resolveActiveSwitchNode(_detectedNodes.value, settings, decision)
                    if (activeNode != null) {
                        val curVal = nodeDetector.readSysfs(activeNode.path)
                        if (curVal != null && curVal.trim() == activeNode.normalValue) {
                            drifted = true
                        }
                    }
                } else if (settings.currentLimiterEnabled && decision.targetCurrentMa != null) {
                    val currentNodes = _detectedNodes.value.writableCurrentLimitNodes
                    for (node in currentNodes) {
                        val expected = KernelNodeParser.formatCurrentLimitForKernel(
                            limitMa = decision.targetCurrentMa,
                            sampleRawValue = savedOriginalCurrentLimits[node.path] ?: node.currentValue
                        )
                        val curVal = nodeDetector.readSysfs(node.path)
                        if (curVal != null && curVal.trim() != expected) {
                            drifted = true
                            break
                        }
                    }
                }
            }

            if (forceWrite || decision != lastAppliedDecision || switchChanged || voltageChanged || drifted) {
                applyDecisionToKernel(decision, settings)
            }
            decision
        }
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
        val selectedSwitch = resolveActiveSwitchNode(nodes, settings, decision)
        val previousSwitchPath = lastAppliedSwitchPath
        if (previousSwitchPath != null && previousSwitchPath != settings.selectedSwitchPath) {
            nodes.writableSwitchNodes.firstOrNull { it.path == previousSwitchPath }?.let { prev ->
                commands += KernelNodeDetector.writeCmd(prev.path, prev.normalValue)
            }
        }

        if (decision.enableBypass || !decision.allowCharging) {
            selectedSwitch?.let { node ->
                commands += KernelNodeDetector.writeCmd(node.path, node.restrictValue)
            }
            if (!decision.enableBypass && selectedSwitch?.capability != NodeCapability.CHARGE_CONTROL_LIMIT) {
                nodes.controlLimitNode?.takeIf { it.writable }?.let { node ->
                    commands += KernelNodeDetector.writeCmd(node.path, node.restrictValue)
                }
            }
        } else {
            nodes.bypassNode?.takeIf { it.writable }?.let { node ->
                commands += KernelNodeDetector.writeCmd(node.path, node.normalValue)
            }
            nodes.switchNode?.takeIf { it.writable }?.let { node ->
                commands += KernelNodeDetector.writeCmd(node.path, node.normalValue)
            }
            nodes.controlLimitNode?.takeIf { it.writable }?.let { node ->
                commands += KernelNodeDetector.writeCmd(node.path, node.normalValue)
            }
            selectedSwitch?.let { node ->
                val cmd = KernelNodeDetector.writeCmd(node.path, node.normalValue)
                if (cmd !in commands) commands += cmd
            }
        }

        // Handle ALL writable current limit nodes (e.g. Qualcomm qpnp-smb5 has multiple voters:
        // constant_charge_current_max, constant_charge_current, usb/current_max)
        val currentNodes = nodes.writableCurrentLimitNodes
        if (currentNodes.isNotEmpty()) {
            val targetMa = decision.targetCurrentMa
            if (targetMa != null && settings.currentLimiterEnabled) {
                for (node in currentNodes) {
                    val orig = savedOriginalCurrentLimits.getOrPut(node.path) {
                        node.currentValue ?: nodeDetector.readSysfs(node.path) ?: ""
                    }.takeIf { it.isNotBlank() }
                    val formatted = KernelNodeParser.formatCurrentLimitForKernel(
                        limitMa = targetMa,
                        sampleRawValue = orig ?: node.currentValue
                    )
                    commands += KernelNodeDetector.writeCmd(node.path, formatted)
                }
            } else {
                for ((path, orig) in savedOriginalCurrentLimits) {
                    if (orig.isNotBlank()) {
                        commands += KernelNodeDetector.writeCmd(path, orig)
                    }
                }
            }
        }

        // Handle voltage limit node (safe Li-ion ceiling in mV / µV)
        val voltageNode = nodes.voltageLimitNode?.takeIf { it.writable }
        val targetVoltageMv = if (settings.voltageLimiterEnabled) {
            settings.maxChargeVoltageMv.coerceIn(3_900, 4_450)
        } else {
            null
        }
        if (voltageNode != null) {
            if (targetVoltageMv != null) {
                if (savedOriginalVoltageLimitRaw == null) {
                    savedOriginalVoltageLimitRaw = voltageNode.currentValue ?: nodeDetector.readSysfs(voltageNode.path)
                }
                val formatted = KernelNodeParser.formatVoltageLimitForKernel(
                    limitMv = targetVoltageMv,
                    sampleRawValue = savedOriginalVoltageLimitRaw ?: voltageNode.currentValue
                )
                commands += KernelNodeDetector.writeCmd(voltageNode.path, formatted)
            } else {
                savedOriginalVoltageLimitRaw?.let { orig ->
                    commands += KernelNodeDetector.writeCmd(voltageNode.path, orig)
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
        } else if (settings.currentLimiterEnabled && decision.targetCurrentMa != null && currentNodes.isEmpty()) {
            _lastControlLog.value = "Current limit unavailable: no writable current-limit node"
        } else if (settings.voltageLimiterEnabled && voltageNode == null) {
            _lastControlLog.value = "Voltage limit unavailable: no writable voltage-limit node"
        }
        lastAppliedDecision = decision
        lastAppliedVoltageMv = targetVoltageMv
        lastAppliedSwitchPath = settings.selectedSwitchPath
    }

    private fun resolveActiveSwitchNode(
        nodes: DetectedNodes,
        settings: FluxChargeSettings,
        decision: ChargeDecision
    ) = settings.selectedSwitchPath
        ?.let { path -> nodes.writableSwitchNodes.firstOrNull { it.path == path } }
        ?: if (decision.enableBypass) {
            nodes.bypassNode?.takeIf { it.writable } ?: nodes.switchNode?.takeIf { it.writable }
        } else {
            nodes.switchNode?.takeIf { it.writable }
                ?: nodes.bypassNode?.takeIf { it.writable }
                ?: nodes.controlLimitNode?.takeIf { it.writable }
        }

    /**
     * Safety Watchdog emergency reset: restores standard charging control nodes
     * under `/sys/class/power_supply/` to factory defaults.
     */
    suspend fun emergencyReset(): Boolean = withContext(Dispatchers.IO) {
        applyMutex.withLock {
            val origVoltage = savedOriginalVoltageLimitRaw
            val voltagePath = _detectedNodes.value.voltageLimitNode?.path
            val baseScript = buildEmergencyResetScript(
                originalCurrentLimitRaw = null,
                currentLimitNodePath = null,
                originalVoltageLimitRaw = origVoltage,
                voltageLimitNodePath = voltagePath
            )
            val restoreCurrentCmds = savedOriginalCurrentLimits.entries
                .filter { it.value.isNotBlank() }
                .joinToString("; ") { (path, orig) ->
                    "${KernelNodeDetector.writeCmd(path, orig)} 2>/dev/null"
                }
            val script = if (restoreCurrentCmds.isNotEmpty()) {
                "$restoreCurrentCmds; $baseScript"
            } else {
                baseScript
            }
            val res = privilegeManager.exec(script)
            runCatching { preferencesRepository.setManualBypassEnabled(false) }
            runCatching { preferencesRepository.recordWatchdogReset(System.currentTimeMillis()) }
            lastAppliedDecision = null
            lastAppliedVoltageMv = null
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

    /**
     * Active non-destructive verification of the primary writable control node.
     * Temporarily writes restrictValue for 3 seconds while plugged in, checks whether
     * charging stops (status Discharging/Not charging or current <= 50 mA), and ALWAYS
     * restores the original value in finally.
     */
    suspend fun verifyPrimaryNode(): String = withContext(Dispatchers.IO) {
        if (_isVerifyingNode.value) return@withContext _lastControlLog.value
        if (privilegeManager.privilegeState.value.mode != PrivilegeMode.ROOT) {
            return@withContext "Verify skipped: Root required".also { _lastControlLog.value = it }
        }
        val targets = _detectedNodes.value.writableSwitchNodes
        if (targets.isEmpty()) {
            return@withContext "Verify skipped: no writable switch nodes".also { _lastControlLog.value = it }
        }

        val initial = telemetryReader.read()
        _telemetry.value = initial
        if (!initial.isPluggedIn) {
            return@withContext "Verify skipped: connect charger first".also { _lastControlLog.value = it }
        }

        _isVerifyingNode.value = true
        applyMutex.withLock {
            val summary = mutableListOf<String>()
            var bestNodePath: String? = null
            try {
                for (target in targets) {
                    val before = telemetryReader.read()
                    val orig = nodeDetector.readSysfs(target.path) ?: target.normalValue
                    try {
                        val writeRes = privilegeManager.exec(KernelNodeDetector.writeCmd(target.path, target.restrictValue))
                        if (!writeRes.isSuccess) {
                            summary += "${target.name}: WRITE ERR"
                            continue
                        }
                        delay(3_000L)
                        val after = telemetryReader.read()
                        _telemetry.value = after
                        val isIdle = after.statusCode == BatteryManager.BATTERY_STATUS_NOT_CHARGING ||
                            (after.currentMa in -30..50)
                        val isDischarging = after.statusCode == BatteryManager.BATTERY_STATUS_DISCHARGING ||
                            after.currentMa < -30
                        when {
                            isIdle -> {
                                summary += "${target.name}: OK (IDLE ${after.currentMa} mA)"
                                if (bestNodePath == null) bestNodePath = target.path
                            }
                            isDischarging -> {
                                summary += "${target.name}: OK (DISCH ${after.currentMa} mA)"
                                if (bestNodePath == null) bestNodePath = target.path
                            }
                            else -> {
                                summary += "${target.name}: NO EFFECT (${before.currentMa}->${after.currentMa} mA)"
                            }
                        }
                    } finally {
                        runCatching { privilegeManager.exec(KernelNodeDetector.writeCmd(target.path, orig)) }
                    }
                }
                if (bestNodePath != null) {
                    runCatching { preferencesRepository.setSelectedSwitchPath(bestNodePath) }
                }
                val result = summary.joinToString(" | ") +
                    if (bestNodePath != null) " -> Selected ${bestNodePath.substringAfterLast('/')}" else ""
                _lastControlLog.value = result
                result
            } finally {
                lastAppliedDecision = null
                _isVerifyingNode.value = false
            }
        }
    }

    companion object {
        private const val TELEMETRY_INTERVAL_MS = 2_000L
        private const val BACKGROUND_PLUGGED_INTERVAL_MS = 15_000L

        fun buildEmergencyResetScript(
            originalCurrentLimitRaw: String? = null,
            currentLimitNodePath: String? = null,
            originalVoltageLimitRaw: String? = null,
            voltageLimitNodePath: String? = null
        ): String = buildString {
            append("for d in /sys/class/power_supply/*; do ")
            append("[ -w \"\$d/charging_enabled\" ] && printf '1' > \"\$d/charging_enabled\" 2>/dev/null; ")
            append("[ -w \"\$d/battery_charging_enabled\" ] && printf '1' > \"\$d/battery_charging_enabled\" 2>/dev/null; ")
            append("[ -w \"\$d/mmi_charging_enable\" ] && printf '1' > \"\$d/mmi_charging_enable\" 2>/dev/null; ")
            append("[ -w \"\$d/charge_enabled\" ] && printf '1' > \"\$d/charge_enabled\" 2>/dev/null; ")
            append("[ -w \"\$d/chg_enable\" ] && printf '1' > \"\$d/chg_enable\" 2>/dev/null; ")
            append("[ -w \"\$d/charger_enabled\" ] && printf '1' > \"\$d/charger_enabled\" 2>/dev/null; ")
            append("[ -w \"\$d/enable_charger\" ] && printf '1' > \"\$d/enable_charger\" 2>/dev/null; ")
            append("[ -w \"\$d/input_suspend\" ] && printf '0' > \"\$d/input_suspend\" 2>/dev/null; ")
            append("[ -w \"\$d/battery_input_suspend\" ] && printf '0' > \"\$d/battery_input_suspend\" 2>/dev/null; ")
            append("[ -w \"\$d/batt_slate_mode\" ] && printf '0' > \"\$d/batt_slate_mode\" 2>/dev/null; ")
            append("[ -w \"\$d/charging_suspend\" ] && printf '0' > \"\$d/charging_suspend\" 2>/dev/null; ")
            append("[ -w \"\$d/enable_hiz_mode\" ] && printf '0' > \"\$d/enable_hiz_mode\" 2>/dev/null; ")
            append("[ -w \"\$d/op_disable_charge\" ] && printf '0' > \"\$d/op_disable_charge\" 2>/dev/null; ")
            append("[ -w \"\$d/store_mode\" ] && printf '0' > \"\$d/store_mode\" 2>/dev/null; ")
            append("[ -w \"\$d/charge_disable\" ] && printf '0' > \"\$d/charge_disable\" 2>/dev/null; ")
            append("[ -w \"\$d/disable_charging\" ] && printf '0' > \"\$d/disable_charging\" 2>/dev/null; ")
            append("[ -w \"\$d/mtk_disable_charging\" ] && printf '0' > \"\$d/mtk_disable_charging\" 2>/dev/null; ")
            append("[ -w \"\$d/restrict_chg\" ] && printf '0' > \"\$d/restrict_chg\" 2>/dev/null; ")
            append("[ -w \"\$d/smartchg_stop_charging\" ] && printf '0' > \"\$d/smartchg_stop_charging\" 2>/dev/null; ")
            append("[ -w \"\$d/bd_trickle_enable\" ] && printf '0' > \"\$d/bd_trickle_enable\" 2>/dev/null; ")
            append("[ -w \"\$d/charge_control_limit\" ] && printf '0' > \"\$d/charge_control_limit\" 2>/dev/null; ")
            append("done; ")
            if (!originalCurrentLimitRaw.isNullOrBlank() && !currentLimitNodePath.isNullOrBlank()) {
                val p = KernelNodeDetector.shellQuote(currentLimitNodePath)
                val v = KernelNodeDetector.shellQuote(originalCurrentLimitRaw)
                append("[ -w $p ] && printf '%s' $v > $p 2>/dev/null; ")
            }
            if (!originalVoltageLimitRaw.isNullOrBlank() && !voltageLimitNodePath.isNullOrBlank()) {
                val p = KernelNodeDetector.shellQuote(voltageLimitNodePath)
                val v = KernelNodeDetector.shellQuote(originalVoltageLimitRaw)
                append("[ -w $p ] && printf '%s' $v > $p 2>/dev/null; ")
            }
            append("true")
        }
    }
}
