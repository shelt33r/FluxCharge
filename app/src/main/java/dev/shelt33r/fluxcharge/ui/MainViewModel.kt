package dev.shelt33r.fluxcharge.ui

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.shelt33r.fluxcharge.FluxChargeApp
import dev.shelt33r.fluxcharge.R
import dev.shelt33r.fluxcharge.data.AppLanguage
import dev.shelt33r.fluxcharge.data.ChargingSessionEntry
import dev.shelt33r.fluxcharge.data.CycleHistoryEntry
import dev.shelt33r.fluxcharge.data.FluxChargeSettings
import dev.shelt33r.fluxcharge.data.SettingsBackupSerializer
import dev.shelt33r.fluxcharge.data.TemplateFontOption
import dev.shelt33r.fluxcharge.system.ChargeMonitorService
import dev.shelt33r.fluxcharge.system.QuickSettingsTileService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as FluxChargeApp
    private val repo = app.container.preferencesRepository
    private val privilegeManager = app.container.privilegeManager
    private val tracker = app.container.foregroundAppTracker
    private val chargeController = app.container.chargeController

    val settings: StateFlow<FluxChargeSettings> = repo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = FluxChargeSettings()
    )

    val cycleHistory: StateFlow<List<CycleHistoryEntry>> = repo.cycleHistoryFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val sessionHistory: StateFlow<List<ChargingSessionEntry>> = repo.sessionHistoryFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val lastWatchdogResetMs: StateFlow<Long> = repo.lastWatchdogResetMsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0L
    )

    val setupCompleted: StateFlow<Boolean?> = repo.setupCompletedFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    val privilegeState = privilegeManager.privilegeState
    val trackerRunning = tracker.isRunning
    val trackerBackend = tracker.backend
    val foregroundPackage = tracker.foregroundPackage

    val telemetry = chargeController.telemetry
    val detectedNodes = chargeController.detectedNodes
    val healthStats = chargeController.healthStats
    val activeDecision = chargeController.activeDecision
    val alarmSyncStatus = chargeController.alarmSyncStatus
    val lastControlLog = chargeController.lastControlLog
    val isScanningNodes = chargeController.isScanningNodes
    val isVerifyingNode = chargeController.isVerifyingNode
    val detectedMaxCurrentMa = chargeController.detectedMaxCurrentMa

    private val _shellOutput = MutableStateFlow("")
    val shellOutput: StateFlow<String> = _shellOutput.asStateFlow()

    private val _backupStatus = MutableStateFlow<String?>(null)
    val backupStatus: StateFlow<String?> = _backupStatus.asStateFlow()

    fun refreshPrivilegesAndNodes() {
        viewModelScope.launch {
            privilegeManager.refreshPrivileges()
            chargeController.scanNodesAndHealth()
            chargeController.evaluateAndApplyNow(forceWrite = false)
            QuickSettingsTileService.requestSync(app)
        }
    }

    /**
     * Light resume check: avoids heavy per-node write probing on every Activity resume.
     * Full scan runs only when no nodes are cached or the privilege mode actually changed.
     */
    fun refreshPrivilegesLight() {
        viewModelScope.launch {
            val prevMode = privilegeManager.privilegeState.value.mode
            val newState = privilegeManager.refreshPrivileges()
            if (chargeController.detectedNodes.value.allNodes.isEmpty() || newState.mode != prevMode) {
                chargeController.scanNodesAndHealth()
            }
            chargeController.evaluateAndApplyNow(forceWrite = false)
        }
    }

    fun completeSetup() {
        viewModelScope.launch {
            repo.setSetupCompleted(true)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun scanNodes() {
        viewModelScope.launch {
            chargeController.scanNodesAndHealth()
        }
    }

    fun verifyPrimaryNode() {
        viewModelScope.launch {
            chargeController.verifyPrimaryNode()
        }
    }

    fun setUiVisible(visible: Boolean) {
        chargeController.setUiVisible(visible)
    }

    fun refreshHealthStats() {
        viewModelScope.launch {
            chargeController.refreshHealthStats()
        }
    }

    fun saveHealthSnapshot() {
        viewModelScope.launch {
            chargeController.captureHealthSnapshot()
        }
    }

    fun clearCycleHistory() {
        viewModelScope.launch {
            repo.clearCycleHistory()
        }
    }

    fun clearSessionHistory() {
        viewModelScope.launch {
            repo.clearSessionHistory()
        }
    }

    fun requestShizukuPermission() {
        privilegeManager.requestShizukuPermission()
    }

    fun connectAdb(port: Int) {
        viewModelScope.launch {
            val ok = privilegeManager.connectAdb(port)
            _shellOutput.value = if (ok) "ADB connected on 127.0.0.1:$port" else "ADB connection failed on port $port"
        }
    }

    fun disconnectAdb() {
        viewModelScope.launch {
            privilegeManager.disconnectAdb()
            _shellOutput.value = "ADB disconnected"
        }
    }

    fun runShellId() {
        viewModelScope.launch {
            val res = privilegeManager.exec("id")
            _shellOutput.value = buildString {
                append("exit=").append(res.exitCode)
                if (res.stdout.isNotBlank()) append(" | ").append(res.stdout)
                if (res.stderr.isNotBlank()) append(" | err: ").append(res.stderr)
            }
        }
    }

    fun toggleTracker() {
        viewModelScope.launch {
            if (tracker.isRunning.value) {
                tracker.stop()
            } else {
                tracker.start()
            }
        }
    }

    // Charge Limiter
    fun setChargeLimiterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setChargeLimiterEnabled(enabled)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setStopAndResumeLimits(stopPercent: Int, resumePercent: Int) {
        viewModelScope.launch {
            repo.setStopAndResumeLimits(stopPercent, resumePercent)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    // Bypass Charging
    fun setManualBypassEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setManualBypassEnabled(enabled)
            QuickSettingsTileService.requestSync(app)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setGameBypassEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setGameBypassEnabled(enabled)
            if (enabled) {
                if (!tracker.isRunning.value) {
                    tracker.start()
                }
            } else {
                if (tracker.isRunning.value) {
                    tracker.stop()
                }
            }
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun addGamePackage(pkg: String) {
        viewModelScope.launch {
            repo.addGamePackage(pkg)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun removeGamePackage(pkg: String) {
        viewModelScope.launch {
            repo.removeGamePackage(pkg)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setThermalBypassEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setThermalBypassEnabled(enabled)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setThermalBypassThresholdC(tempC: Float) {
        viewModelScope.launch {
            repo.setThermalBypassThresholdC(tempC)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setBypassLowBatteryFloorEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setBypassLowBatteryFloorEnabled(enabled)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setBypassLowBatteryFloorPercent(percent: Int) {
        viewModelScope.launch {
            repo.setBypassLowBatteryFloorPercent(percent)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setAdaptiveSourceProfilesEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setAdaptiveSourceProfilesEnabled(enabled)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setPolicyNotificationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setPolicyNotificationEnabled(enabled)
            chargeController.evaluateAndApplyNow(forceWrite = false, refreshTelemetry = false)
        }
    }

    fun setStartOnBootEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setStartOnBootEnabled(enabled)
            if (enabled) {
                ChargeMonitorService.start(app)
            }
        }
    }

    // Current Limiter
    fun setCurrentLimiterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setCurrentLimiterEnabled(enabled)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setMaxChargeCurrentMa(ma: Int) {
        viewModelScope.launch {
            repo.setMaxChargeCurrentMa(ma)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    // Voltage Limiter
    fun setVoltageLimiterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setVoltageLimiterEnabled(enabled)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setMaxChargeVoltageMv(mv: Int) {
        viewModelScope.launch {
            repo.setMaxChargeVoltageMv(mv)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    // Manual switch selection
    fun selectSwitchPath(path: String?) {
        viewModelScope.launch {
            repo.setSelectedSwitchPath(path)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    // Smart Alarm Sync
    fun setSmartAlarmSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setSmartAlarmSyncEnabled(enabled)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setAlarmTopUpLeadMinutes(minutes: Int) {
        viewModelScope.launch {
            repo.setAlarmTopUpLeadMinutes(minutes)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    fun setAlarmHoldPercent(percent: Int) {
        viewModelScope.launch {
            repo.setAlarmHoldPercent(percent)
            chargeController.evaluateAndApplyNow(forceWrite = true, refreshTelemetry = false)
        }
    }

    // Safety Watchdog
    fun emergencyReset() {
        viewModelScope.launch {
            chargeController.emergencyReset()
        }
    }

    // Appearance & localization
    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            repo.setLanguage(language)
            withContext(Dispatchers.Main) {
                AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.forLanguageTags(language.code)
                )
            }
        }
    }

    fun setFontOption(fontOption: TemplateFontOption) {
        viewModelScope.launch { repo.setFontOption(fontOption) }
    }

    fun setOledMode(enabled: Boolean) {
        viewModelScope.launch { repo.setOledModeEnabled(enabled) }
    }

    fun setStaticBackdrop(enabled: Boolean) {
        viewModelScope.launch { repo.setStaticBackdropEnabled(enabled) }
    }

    fun exportSettingsJson(): String = SettingsBackupSerializer.exportToJson(settings.value)

    fun notifyExportSuccess() {
        _backupStatus.value = app.getString(R.string.backup_export_ok)
    }

    fun importSettingsJson(rawJson: String) {
        viewModelScope.launch {
            val result = SettingsBackupSerializer.importFromJson(rawJson)
            result.onSuccess { imported ->
                repo.applyImportedSettings(imported)
                withContext(Dispatchers.Main) {
                    AppCompatDelegate.setApplicationLocales(
                        LocaleListCompat.forLanguageTags(imported.language.code)
                    )
                }
                chargeController.evaluateAndApplyNow(forceWrite = true)
                _backupStatus.value = app.getString(R.string.backup_import_ok)
            }.onFailure {
                _backupStatus.value = app.getString(R.string.backup_error)
            }
        }
    }
}
