package dev.shelt33r.fluxcharge.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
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
import dev.shelt33r.fluxcharge.domain.PowerSource
import dev.shelt33r.fluxcharge.domain.SmartAlarmEvaluator
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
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
 * (Charge Limiter, Bypass Charging, Current/Voltage Limiter, Smart Alarm Sync),
 * economical charging session tracking, and the Safety Watchdog.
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
    private val originalsStore = KernelOriginalLimitsStore(context)
    private val watchdogHeartbeat = WatchdogHeartbeatManager(privilegeManager, originalsStore)
    private val policyNotifier = PolicyNotificationManager(context)
    private val sessionTracker = ChargingSessionTracker()

    private val applyMutex = Mutex()
    private val evaluateMutex = Mutex()
    private val wakeupChannel = Channel<Unit>(Channel.CONFLATED)
    private val latestBatteryIntent = AtomicReference<Intent?>(null)

    @Volatile
    private var uiVisible: Boolean = false

    @Volatile
    private var screenOn: Boolean = runCatching {
        appContext.getSystemService(PowerManager::class.java)?.isInteractive != false
    }.getOrDefault(true)

    @Volatile
    private var batteryReceiverRegistered: Boolean = false

    @Volatile
    private var lastDriftCheckElapsedMs: Long = 0L

    private val _isVerifyingNode = MutableStateFlow(false)
    val isVerifyingNode: StateFlow<Boolean> = _isVerifyingNode.asStateFlow()

    private val powerAndScreenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_SCREEN_ON -> screenOn = true
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED -> latestBatteryIntent.set(null)
            }
            wakeupChannel.trySend(Unit)
        }
    }

    private val batteryChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                latestBatteryIntent.set(intent)
                wakeupChannel.trySend(Unit)
            }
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

    private val _detectedMaxCurrentMa = MutableStateFlow<Int?>(null)
    val detectedMaxCurrentMa: StateFlow<Int?> = _detectedMaxCurrentMa.asStateFlow()

    private val savedOriginalCurrentLimits = ConcurrentHashMap<String, String>().apply {
        putAll(originalsStore.loadCurrentLimits())
    }

    @Volatile
    private var savedOriginalVoltageLimitPath: String? = originalsStore.loadVoltageLimit()?.first

    @Volatile
    private var savedOriginalVoltageLimitRaw: String? = originalsStore.loadVoltageLimit()?.second

    @Volatile
    private var lastAppliedDecision: ChargeDecision? = null

    @Volatile
    private var lastAppliedVoltageMv: Int? = null

    @Volatile
    private var lastAppliedSwitchPath: String? = null

    @Volatile
    private var lastAppliedPluggedIn: Boolean? = null

    @Volatile
    private var lastRestrictionAppliedElapsedMs: Long = 0L

    @Volatile
    private var switchDropsPluggedState: Boolean = false

    private var pollingJob: Job? = null

    init {
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            ContextCompat.registerReceiver(
                appContext,
                powerAndScreenReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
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
            updateBatteryReceiverSubscription(shouldListen = true)
            wakeupChannel.trySend(Unit)
        }
    }

    private fun updateBatteryReceiverSubscription(shouldListen: Boolean) {
        if (shouldListen == batteryReceiverRegistered) return
        if (shouldListen) {
            runCatching {
                ContextCompat.registerReceiver(
                    appContext,
                    batteryChangedReceiver,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                batteryReceiverRegistered = true
            }
        } else {
            runCatching { appContext.unregisterReceiver(batteryChangedReceiver) }
            batteryReceiverRegistered = false
            latestBatteryIntent.set(null)
        }
    }

    fun startMonitoring() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch(Dispatchers.IO) {
            if (_detectedNodes.value.allNodes.isEmpty()) {
                runCatching { scanNodesAndHealth() }
            }
            while (isActive) {
                var effectivePluggedIn = false
                try {
                    evaluateAndApplyNow(forceWrite = false, refreshTelemetry = true)
                    val settings = preferencesRepository.settingsFlow.first()
                    val wasRestricted = lastAppliedDecision?.let { !it.allowCharging || it.enableBypass } == true
                    effectivePluggedIn = _telemetry.value.isPluggedIn ||
                        settings.manualBypassEnabled ||
                        (wasRestricted && switchDropsPluggedState)
                    syncTrackerWithPowerState(settings, effectivePluggedIn)
                    updateBatteryReceiverSubscription(shouldListen = effectivePluggedIn || uiVisible)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }

                when {
                    uiVisible && screenOn ->
                        withTimeoutOrNull(TELEMETRY_INTERVAL_MS) { wakeupChannel.receive() }
                    !screenOn && effectivePluggedIn -> {
                        // Zero periodic polling with screen off: sleep strictly until ACTION_BATTERY_CHANGED,
                        // power disconnect, screen on, or Smart Alarm top-up window start.
                        val status = _alarmSyncStatus.value
                        val topUpAt = status.topUpStartEpochMs
                        if (status.phase == AlarmSyncPhase.HOLD_AT_LIMIT && topUpAt != null) {
                            val waitMs = (topUpAt - System.currentTimeMillis()).coerceAtLeast(1_000L)
                            withTimeoutOrNull(waitMs) { wakeupChannel.receive() }
                        } else {
                            wakeupChannel.receive()
                        }
                    }
                    effectivePluggedIn ->
                        withTimeoutOrNull(BACKGROUND_SCREEN_ON_INTERVAL_MS) { wakeupChannel.receive() }
                    else ->
                        wakeupChannel.receive()
                }
            }
        }
    }

    private suspend fun syncTrackerWithPowerState(settings: FluxChargeSettings, effectivePluggedIn: Boolean) {
        if (!settings.gameBypassEnabled) return
        if (effectivePluggedIn && !foregroundAppTracker.isRunning.value) {
            foregroundAppTracker.start()
        } else if (!effectivePluggedIn && foregroundAppTracker.isRunning.value) {
            foregroundAppTracker.stop()
        }
    }

    suspend fun scanNodesAndHealth() = withContext(Dispatchers.IO) {
        if (_isScanningNodes.value) return@withContext
        _isScanningNodes.value = true
        try {
            val nodes = nodeDetector.detect()
            _detectedNodes.value = nodes
            val detectedMax = KernelNodeParser.detectMaxCurrentMa(nodes, savedOriginalCurrentLimits)
                ?: nodeDetector.readSysfs("/sys/class/power_supply/usb/hw_current_max")
                    ?.let { KernelNodeParser.normalizeMicroToMilli(it) }
                    ?.takeIf { it in 500..15_000 }
            if (detectedMax != null) {
                _detectedMaxCurrentMa.value = maxOf(_detectedMaxCurrentMa.value ?: 0, detectedMax)
            }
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
        val tel = telemetryReader.read(latestBatteryIntent.get())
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
                telemetryReader.read(latestBatteryIntent.get()).also { _telemetry.value = it }
            } else {
                _telemetry.value
            }

            val now = System.currentTimeMillis()
            val alarmStatus = SmartAlarmEvaluator.evaluate(
                nowEpochMs = now,
                nextAlarmEpochMs = tel.nextAlarmEpochMs,
                leadMinutes = settings.alarmTopUpLeadMinutes
            )
            _alarmSyncStatus.value = alarmStatus

            // On devices like Redmi Note 7 Pro (violet) and Mi Pad 5 (nabu), input_suspend=1 /
            // charging_enabled=0 drops EXTRA_PLUGGED to 0. If that happens right after we apply a
            // restriction, latch switchDropsPluggedState so Charge Limiter / Bypass does not
            // oscillate on/off infinitely (PAUSE -> fake unplug -> NORMAL -> reconnect -> PAUSE).
            val elapsedNow = SystemClock.elapsedRealtime()
            val wasRestricted = lastAppliedDecision?.let { !it.allowCharging || it.enableBypass } == true
            val justRestricted = wasRestricted &&
                lastRestrictionAppliedElapsedMs > 0L &&
                (elapsedNow - lastRestrictionAppliedElapsedMs) in 0L..RESTRICT_DISCONNECT_SUPPRESS_MS
            if (!tel.isPluggedIn && justRestricted) {
                switchDropsPluggedState = true
            }
            val effectivePluggedIn = tel.isPluggedIn ||
                settings.manualBypassEnabled ||
                (wasRestricted && switchDropsPluggedState)
            val powerSource = when (tel.plugSource) {
                PlugSource.AC -> PowerSource.AC
                PlugSource.USB -> PowerSource.USB
                PlugSource.WIRELESS -> PowerSource.WIRELESS
                PlugSource.NONE -> PowerSource.NONE
            }
            val decision = ChargePolicyEngine.evaluate(
                config = settings.toPolicyConfig(),
                input = ChargeTelemetryInput(
                    batteryPercent = tel.levelPercent,
                    temperatureC = tel.temperatureC,
                    isPluggedIn = effectivePluggedIn,
                    foregroundPackage = foregroundAppTracker.foregroundPackage.value,
                    nowEpochMs = now,
                    nextAlarmEpochMs = tel.nextAlarmEpochMs,
                    previousAction = _activeDecision.value.action,
                    powerSource = powerSource
                )
            )
            _activeDecision.value = decision

            // Zero-overhead session analytics (pure RAM; writes once on unplug >= 60 s)
            val completedSession = sessionTracker.onTelemetry(
                nowEpochMs = now,
                batteryPercent = tel.levelPercent,
                powerWatts = tel.powerWatts,
                temperatureC = tel.temperatureC,
                isPluggedIn = tel.isPluggedIn,
                powerSource = powerSource,
                decision = decision
            )
            if (completedSession != null) {
                runCatching { preferencesRepository.appendSessionHistory(completedSession) }
            }

            val voltageTargetMv = if (settings.voltageLimiterEnabled && effectivePluggedIn) {
                settings.maxChargeVoltageMv.coerceIn(3_900, 4_450)
            } else {
                null
            }
            val switchChanged = settings.selectedSwitchPath != lastAppliedSwitchPath
            val voltageChanged = voltageTargetMv != lastAppliedVoltageMv
            val pluggedChanged = effectivePluggedIn != lastAppliedPluggedIn

            val shouldDriftCheck = !forceWrite &&
                decision == lastAppliedDecision &&
                !switchChanged &&
                !voltageChanged &&
                !pluggedChanged &&
                effectivePluggedIn &&
                privilegeManager.privilegeState.value.mode == PrivilegeMode.ROOT &&
                (uiVisible || (elapsedNow - lastDriftCheckElapsedMs) >= DRIFT_CHECK_INTERVAL_MS)

            var drifted = false
            if (shouldDriftCheck) {
                lastDriftCheckElapsedMs = elapsedNow
                drifted = checkKernelDrift(settings, decision)
            }

            if (forceWrite || decision != lastAppliedDecision || switchChanged || voltageChanged || pluggedChanged || drifted) {
                applyDecisionToKernel(decision, settings, effectivePluggedIn)
            }

            policyNotifier.update(
                enabled = settings.policyNotificationEnabled,
                decision = decision,
                batteryPercent = tel.levelPercent
            )
            decision
        }
    }

    private suspend fun checkKernelDrift(
        settings: FluxChargeSettings,
        decision: ChargeDecision
    ): Boolean {
        val nodes = _detectedNodes.value
        val pathsToRead = mutableListOf<String>()
        val activeSwitch = if (!decision.allowCharging || decision.enableBypass) {
            resolveActiveSwitchNode(nodes, settings, decision)?.also { pathsToRead += it.path }
        } else {
            null
        }
        val currentNodes = if (decision.targetCurrentMa != null && decision.allowCharging && !decision.enableBypass) {
            nodes.writableCurrentLimitNodes.onEach { pathsToRead += it.path }
        } else {
            emptyList()
        }
        if (pathsToRead.isEmpty()) return false

        val values = nodeDetector.readSysfsBatch(pathsToRead)
        if (activeSwitch != null) {
            val curVal = values[activeSwitch.path]
            if (curVal != null && curVal.trim() == activeSwitch.normalValue) {
                return true
            }
        }
        val targetMa = decision.targetCurrentMa
        if (targetMa != null) {
            for (node in currentNodes) {
                val expected = KernelNodeParser.formatCurrentLimitForKernel(
                    limitMa = targetMa,
                    sampleRawValue = savedOriginalCurrentLimits[node.path] ?: node.currentValue
                )
                val curVal = values[node.path]
                if (curVal != null && curVal.trim() != expected) {
                    return true
                }
            }
        }
        return false
    }

    private suspend fun applyDecisionToKernel(
        decision: ChargeDecision,
        settings: FluxChargeSettings,
        effectivePluggedIn: Boolean
    ) = applyMutex.withLock {
        if (privilegeManager.privilegeState.value.mode == PrivilegeMode.STANDARD) {
            lastAppliedDecision = decision
            lastAppliedPluggedIn = effectivePluggedIn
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

        // Handle ALL writable current limit nodes
        val currentNodes = nodes.writableCurrentLimitNodes
        var originalsChanged = false
        if (currentNodes.isNotEmpty()) {
            val targetMa = decision.targetCurrentMa
            if (targetMa != null && effectivePluggedIn) {
                for (node in currentNodes) {
                    val orig = savedOriginalCurrentLimits.getOrPut(node.path) {
                        val readVal = node.currentValue ?: nodeDetector.readSysfs(node.path) ?: ""
                        if (readVal.isNotBlank()) originalsChanged = true
                        readVal
                    }.takeIf { it.isNotBlank() }
                    val formatted = KernelNodeParser.formatCurrentLimitForKernel(
                        limitMa = targetMa,
                        sampleRawValue = orig ?: node.currentValue
                    )
                    commands += KernelNodeDetector.writeCmd(node.path, formatted)
                }
                if (originalsChanged) {
                    originalsStore.saveCurrentLimits(savedOriginalCurrentLimits)
                }
            } else {
                for ((path, orig) in savedOriginalCurrentLimits) {
                    if (orig.isNotBlank()) {
                        commands += KernelNodeDetector.writeCmd(path, orig)
                    }
                }
            }
        }

        // Handle voltage limit node (only apply when plugged in; restore when unplugged)
        val voltageNode = nodes.voltageLimitNode?.takeIf { it.writable }
        val targetVoltageMv = if (settings.voltageLimiterEnabled && effectivePluggedIn) {
            settings.maxChargeVoltageMv.coerceIn(3_900, 4_450)
        } else {
            null
        }
        if (voltageNode != null) {
            if (targetVoltageMv != null) {
                if (savedOriginalVoltageLimitRaw == null) {
                    val orig = voltageNode.currentValue ?: nodeDetector.readSysfs(voltageNode.path)
                    if (!orig.isNullOrBlank()) {
                        savedOriginalVoltageLimitPath = voltageNode.path
                        savedOriginalVoltageLimitRaw = orig
                        originalsStore.saveVoltageLimit(voltageNode.path, orig)
                    }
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
        } else if (settings.voltageLimiterEnabled && effectivePluggedIn && voltageNode == null) {
            _lastControlLog.value = "Voltage limit unavailable: no writable voltage-limit node"
        }

        val isRestricted = decision.enableBypass || !decision.allowCharging
        originalsStore.setRestrictionActive(isRestricted)
        if (isRestricted) {
            lastRestrictionAppliedElapsedMs = SystemClock.elapsedRealtime()
            val resetScript = buildEmergencyResetScript(
                originalCurrentLimits = savedOriginalCurrentLimits,
                originalVoltageLimitRaw = savedOriginalVoltageLimitRaw,
                voltageLimitNodePath = savedOriginalVoltageLimitPath ?: nodes.voltageLimitNode?.path
            )
            watchdogHeartbeat.ensureActive(resetScript)
        } else {
            lastRestrictionAppliedElapsedMs = 0L
            switchDropsPluggedState = false
            watchdogHeartbeat.disarm()
        }

        lastAppliedDecision = decision
        lastAppliedVoltageMv = targetVoltageMv
        lastAppliedSwitchPath = settings.selectedSwitchPath
        lastAppliedPluggedIn = effectivePluggedIn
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
     * under `/sys/class/power_supply/` and vendor/platform paths to factory defaults.
     */
    suspend fun emergencyReset(): Boolean = withContext(Dispatchers.IO) {
        applyMutex.withLock {
            val origVoltage = savedOriginalVoltageLimitRaw
            val voltagePath = savedOriginalVoltageLimitPath ?: _detectedNodes.value.voltageLimitNode?.path
            val script = buildEmergencyResetScript(
                originalCurrentLimits = savedOriginalCurrentLimits,
                originalVoltageLimitRaw = origVoltage,
                voltageLimitNodePath = voltagePath
            )
            val res = privilegeManager.exec(script)
            originalsStore.setRestrictionActive(false)
            watchdogHeartbeat.disarm()
            policyNotifier.cancel()
            runCatching { preferencesRepository.setManualBypassEnabled(false) }
            runCatching { preferencesRepository.recordWatchdogReset(System.currentTimeMillis()) }
            QuickSettingsTileService.requestSync(appContext)
            lastAppliedDecision = null
            lastAppliedVoltageMv = null
            lastAppliedPluggedIn = null
            lastRestrictionAppliedElapsedMs = 0L
            switchDropsPluggedState = false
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

        val initial = telemetryReader.read(latestBatteryIntent.get())
        _telemetry.value = initial
        if (!initial.isPluggedIn) {
            return@withContext "Verify skipped: connect charger first".also { _lastControlLog.value = it }
        }

        _isVerifyingNode.value = true
        applyMutex.withLock {
            val summary = mutableListOf<String>()
            var bestNodePath: String? = null
            var bestIsIdle = false
            try {
                for ((index, target) in targets.withIndex()) {
                    _lastControlLog.value = "Testing ${index + 1}/${targets.size}: ${target.name}…"
                    val before = telemetryReader.read(latestBatteryIntent.get())
                    val orig = nodeDetector.readSysfs(target.path) ?: target.normalValue
                    try {
                        val writeRes = privilegeManager.exec(KernelNodeDetector.writeCmd(target.path, target.restrictValue))
                        if (!writeRes.isSuccess) {
                            summary += "${target.name}: WRITE ERR"
                            continue
                        }
                        delay(3_000L)
                        val after = telemetryReader.read(latestBatteryIntent.get())
                        _telemetry.value = after
                        val isIdle = after.statusCode == BatteryManager.BATTERY_STATUS_NOT_CHARGING ||
                            (after.currentMa in -30..50)
                        val isDischarging = after.statusCode == BatteryManager.BATTERY_STATUS_DISCHARGING ||
                            after.currentMa < -30
                        when {
                            isIdle -> {
                                summary += "${target.name}: OK (IDLE ${after.currentMa} mA)"
                                // True Bypass (IDLE) always beats input-cut (DISCH).
                                if (!bestIsIdle) {
                                    bestNodePath = target.path
                                    bestIsIdle = true
                                }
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
                lastRestrictionAppliedElapsedMs = 0L
                switchDropsPluggedState = false
                _isVerifyingNode.value = false
            }
        }
    }

    companion object {
        private const val TELEMETRY_INTERVAL_MS = 2_000L
        private const val BACKGROUND_SCREEN_ON_INTERVAL_MS = 30_000L
        private const val DRIFT_CHECK_INTERVAL_MS = 60_000L
        private const val RESTRICT_DISCONNECT_SUPPRESS_MS = 8_000L

        private val RESET_NODE_VALUES = listOf(
            "charging_enabled" to "1",
            "battery_charging_enabled" to "1",
            "mmi_charging_enable" to "1",
            "charge_enabled" to "1",
            "chg_enable" to "1",
            "charger_enabled" to "1",
            "enable_charger" to "1",
            "en_power_path" to "1",
            "input_suspend" to "0",
            "battery_input_suspend" to "0",
            "bypass_charger" to "0",
            "batt_slate_mode" to "0",
            "charging_suspend" to "0",
            "enable_hiz_mode" to "0",
            "op_disable_charge" to "0",
            "store_mode" to "0",
            "charge_disable" to "0",
            "disable_charging" to "0",
            "mtk_disable_charging" to "0",
            "restrict_chg" to "0",
            "smartchg_stop_charging" to "0",
            "bd_trickle_enable" to "0",
            "vbus_disable" to "0",
            "current_cmd" to "0 0",
            "charge_control_limit" to "0"
        )

        fun buildEmergencyResetScript(
            originalCurrentLimits: Map<String, String> = emptyMap(),
            originalVoltageLimitRaw: String? = null,
            voltageLimitNodePath: String? = null
        ): String = buildString {
            for ((path, orig) in originalCurrentLimits) {
                if (path.isNotBlank() && orig.isNotBlank()) {
                    val p = KernelNodeDetector.shellQuote(path)
                    val v = KernelNodeDetector.shellQuote(orig)
                    append("[ -e $p ] && (chmod 644 $p 2>/dev/null; printf '%s' $v > $p 2>/dev/null); ")
                }
            }
            if (!originalVoltageLimitRaw.isNullOrBlank() && !voltageLimitNodePath.isNullOrBlank()) {
                val p = KernelNodeDetector.shellQuote(voltageLimitNodePath)
                val v = KernelNodeDetector.shellQuote(originalVoltageLimitRaw)
                append("[ -e $p ] && (chmod 644 $p 2>/dev/null; printf '%s' $v > $p 2>/dev/null); ")
            }
            append("for d in /sys/class/power_supply/* /sys/devices/platform/charger /sys/devices/platform/mt_charger /proc/mtk_battery_cmd; do ")
            append("[ -d \"\$d\" ] || continue; ")
            for ((nodeName, normalValue) in RESET_NODE_VALUES) {
                append("[ -e \"\$d/$nodeName\" ] && (chmod 644 \"\$d/$nodeName\" 2>/dev/null; printf '%s' '$normalValue' > \"\$d/$nodeName\" 2>/dev/null); ")
            }
            append("done; true")
        }
    }
}
