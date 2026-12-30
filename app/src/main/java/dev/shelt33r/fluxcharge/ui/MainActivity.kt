package dev.shelt33r.fluxcharge.ui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shelt33r.fluxcharge.data.AppLanguage
import dev.shelt33r.fluxcharge.ui.components.FloatingPillNavBar
import dev.shelt33r.fluxcharge.ui.components.TemplateTab
import dev.shelt33r.fluxcharge.ui.components.TemplateTopBar
import dev.shelt33r.fluxcharge.ui.screens.AnalyticsScreen
import dev.shelt33r.fluxcharge.ui.screens.HomeScreen
import dev.shelt33r.fluxcharge.ui.screens.SettingsScreen
import dev.shelt33r.fluxcharge.ui.screens.SetupScreen
import dev.shelt33r.fluxcharge.ui.theme.BackdropGenerator
import dev.shelt33r.fluxcharge.ui.theme.BackdropResult
import dev.shelt33r.fluxcharge.ui.theme.TemplateAppTheme
import dev.shelt33r.fluxcharge.ui.theme.TemplateTheme

class MainActivity : AppCompatActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var skipFirstResumeRefresh = true
    private var batteryOptimizationIgnored by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        if (AppCompatDelegate.getApplicationLocales().isEmpty) {
            val detected = AppLanguage.systemDefault()
            AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags(detected.code)
            )
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        batteryOptimizationIgnored = isIgnoringBatteryOptimizations()
        requestIgnoreBatteryOptimizationsIfNeeded()

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val privilegeState by viewModel.privilegeState.collectAsStateWithLifecycle()
            val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
            val detectedNodes by viewModel.detectedNodes.collectAsStateWithLifecycle()
            val healthStats by viewModel.healthStats.collectAsStateWithLifecycle()
            val activeDecision by viewModel.activeDecision.collectAsStateWithLifecycle()
            val alarmSyncStatus by viewModel.alarmSyncStatus.collectAsStateWithLifecycle()
            val lastControlLog by viewModel.lastControlLog.collectAsStateWithLifecycle()
            val isScanningNodes by viewModel.isScanningNodes.collectAsStateWithLifecycle()
            val isVerifyingNode by viewModel.isVerifyingNode.collectAsStateWithLifecycle()
            val detectedMaxCurrentMa by viewModel.detectedMaxCurrentMa.collectAsStateWithLifecycle()
            val cycleHistory by viewModel.cycleHistory.collectAsStateWithLifecycle()
            val sessionHistory by viewModel.sessionHistory.collectAsStateWithLifecycle()
            val lastWatchdogResetMs by viewModel.lastWatchdogResetMs.collectAsStateWithLifecycle()
            val trackerRunning by viewModel.trackerRunning.collectAsStateWithLifecycle()
            val trackerBackend by viewModel.trackerBackend.collectAsStateWithLifecycle()
            val foregroundPackage by viewModel.foregroundPackage.collectAsStateWithLifecycle()
            val shellOutput by viewModel.shellOutput.collectAsStateWithLifecycle()
            val backupStatus by viewModel.backupStatus.collectAsStateWithLifecycle()
            val setupCompleted by viewModel.setupCompleted.collectAsStateWithLifecycle()

            var selectedTab by rememberSaveable { mutableStateOf(TemplateTab.HOME) }
            var backdrop by remember { mutableStateOf<BackdropResult?>(null) }

            val exportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(viewModel.exportSettingsJson().toByteArray(Charsets.UTF_8))
                        }
                        viewModel.notifyExportSuccess()
                    }
                }
            }

            val importLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        val raw = contentResolver.openInputStream(uri)?.use { inp ->
                            inp.bufferedReader(Charsets.UTF_8).readText()
                        }
                        if (!raw.isNullOrBlank()) {
                            viewModel.importSettingsJson(raw)
                        }
                    }
                }
            }

            LaunchedEffect(settings.staticBackdropEnabled, settings.backdropSeedIndex) {
                backdrop = if (settings.staticBackdropEnabled) {
                    BackdropGenerator.getOrCreatePreset(settings.backdropSeedIndex)
                } else {
                    null
                }
            }

            TemplateAppTheme(
                fontOption = settings.fontOption,
                language = settings.language,
                oledMode = settings.oledModeEnabled
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(TemplateTheme.Background)
                ) {
                    val activeBackdrop = backdrop
                    if (activeBackdrop != null && !settings.oledModeEnabled) {
                        Image(
                            bitmap = activeBackdrop.bitmap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(0.65f)
                        )
                    }

                    when (setupCompleted) {
                        null -> Unit
                        false -> SetupScreen(
                            privilegeState = privilegeState,
                            detectedNodes = detectedNodes,
                            onRequestRoot = viewModel::refreshPrivilegesAndNodes,
                            onRequestShizuku = viewModel::requestShizukuPermission,
                            onConnectAdb = viewModel::connectAdb,
                            onContinue = viewModel::completeSetup
                        )
                        true -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                TemplateTopBar(
                                    privilegeState = privilegeState,
                                    batteryPercent = telemetry.levelPercent,
                                    powerWatts = telemetry.powerWatts,
                                    bypassActive = activeDecision.enableBypass,
                                    onPrivilegeClick = { viewModel.refreshPrivilegesAndNodes() }
                                )

                                Box(modifier = Modifier.weight(1f)) {
                                    val listPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 4.dp,
                                        bottom = 104.dp
                                    )
                                    Crossfade(targetState = selectedTab, label = "tabCrossfade") { tab ->
                                        when (tab) {
                                            TemplateTab.HOME -> HomeScreen(
                                                telemetry = telemetry,
                                                settings = settings,
                                                activeDecision = activeDecision,
                                                canControlCharging = privilegeState.mode == dev.shelt33r.fluxcharge.system.PrivilegeMode.ROOT &&
                                                    detectedNodes.writableControlNodes.isNotEmpty(),
                                                canLimitCurrent = privilegeState.mode == dev.shelt33r.fluxcharge.system.PrivilegeMode.ROOT &&
                                                    detectedNodes.currentLimitNode?.writable == true,
                                                canLimitVoltage = privilegeState.mode == dev.shelt33r.fluxcharge.system.PrivilegeMode.ROOT &&
                                                    detectedNodes.voltageLimitNode?.writable == true,
                                                detectedMaxCurrentMa = detectedMaxCurrentMa,
                                                trackerRunning = trackerRunning,
                                                trackerBackend = trackerBackend,
                                                foregroundPackage = foregroundPackage,
                                                lastWatchdogResetMs = lastWatchdogResetMs,
                                                lastControlLog = lastControlLog,
                                                onToggleChargeLimiter = viewModel::setChargeLimiterEnabled,
                                                onChangeLimits = viewModel::setStopAndResumeLimits,
                                                onToggleManualBypass = viewModel::setManualBypassEnabled,
                                                onToggleGameBypass = viewModel::setGameBypassEnabled,
                                                onToggleTracker = viewModel::toggleTracker,
                                                onAddGamePackage = viewModel::addGamePackage,
                                                onRemoveGamePackage = viewModel::removeGamePackage,
                                                onToggleThermalBypass = viewModel::setThermalBypassEnabled,
                                                onChangeThermalThreshold = viewModel::setThermalBypassThresholdC,
                                                onToggleBypassLowBatteryFloor = viewModel::setBypassLowBatteryFloorEnabled,
                                                onChangeBypassLowBatteryFloor = viewModel::setBypassLowBatteryFloorPercent,
                                                onToggleAdaptiveSourceProfiles = viewModel::setAdaptiveSourceProfilesEnabled,
                                                onToggleCurrentLimiter = viewModel::setCurrentLimiterEnabled,
                                                onChangeMaxCurrent = viewModel::setMaxChargeCurrentMa,
                                                onToggleVoltageLimiter = viewModel::setVoltageLimiterEnabled,
                                                onChangeMaxVoltage = viewModel::setMaxChargeVoltageMv,
                                                onEmergencyReset = viewModel::emergencyReset,
                                                contentPadding = listPadding
                                            )
                                            TemplateTab.ANALYTICS -> AnalyticsScreen(
                                                healthStats = healthStats,
                                                alarmSyncStatus = alarmSyncStatus,
                                                settings = settings,
                                                telemetry = telemetry,
                                                cycleHistory = cycleHistory,
                                                sessionHistory = sessionHistory,
                                                onRefreshHealth = viewModel::refreshHealthStats,
                                                onSaveSnapshot = viewModel::saveHealthSnapshot,
                                                onClearHistory = viewModel::clearCycleHistory,
                                                onClearSessions = viewModel::clearSessionHistory,
                                                contentPadding = listPadding
                                            )
                                            TemplateTab.SETTINGS -> SettingsScreen(
                                                settings = settings,
                                                privilegeState = privilegeState,
                                                detectedNodes = detectedNodes,
                                                isScanningNodes = isScanningNodes,
                                                isVerifyingNode = isVerifyingNode,
                                                shellOutput = shellOutput,
                                                lastControlLog = lastControlLog,
                                                backupStatus = backupStatus,
                                                onRefreshPrivileges = viewModel::refreshPrivilegesAndNodes,
                                                onRequestShizuku = viewModel::requestShizukuPermission,
                                                onConnectAdb = viewModel::connectAdb,
                                                onDisconnectAdb = viewModel::disconnectAdb,
                                                onRunShellId = viewModel::runShellId,
                                                onScanNodes = viewModel::scanNodes,
                                                onVerifyNode = viewModel::verifyPrimaryNode,
                                                onSelectSwitchPath = viewModel::selectSwitchPath,
                                                onEmergencyReset = viewModel::emergencyReset,
                                                onToggleAlarmSync = viewModel::setSmartAlarmSyncEnabled,
                                                onChangeAlarmLead = viewModel::setAlarmTopUpLeadMinutes,
                                                onChangeAlarmHold = viewModel::setAlarmHoldPercent,
                                                onTogglePolicyNotification = viewModel::setPolicyNotificationEnabled,
                                                onToggleStartOnBoot = viewModel::setStartOnBootEnabled,
                                                batteryOptimizationIgnored = batteryOptimizationIgnored,
                                                onRequestUnrestrictedBattery = ::openIgnoreBatteryOptimizations,
                                                onSelectLanguage = viewModel::setLanguage,
                                                onSelectFont = viewModel::setFontOption,
                                                onToggleOled = viewModel::setOledMode,
                                                onToggleBackdrop = viewModel::setStaticBackdrop,
                                                onExportJson = {
                                                    exportLauncher.launch("fluxcharge-settings.json")
                                                },
                                                onImportJson = {
                                                    importLauncher.launch(arrayOf("application/json", "text/*"))
                                                },
                                                contentPadding = listPadding
                                            )
                                        }
                                    }
                                }
                            }

                            FloatingPillNavBar(
                                selectedTab = selectedTab,
                                onTabSelected = { selectedTab = it },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.setUiVisible(true)
    }

    override fun onStop() {
        viewModel.setUiVisible(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        batteryOptimizationIgnored = isIgnoringBatteryOptimizations()
        if (skipFirstResumeRefresh) {
            skipFirstResumeRefresh = false
            return
        }
        viewModel.refreshPrivilegesLight()
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestIgnoreBatteryOptimizationsIfNeeded() {
        if (isIgnoringBatteryOptimizations()) return
        val prefs = getSharedPreferences(BATTERY_PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_BATTERY_PROMPTED, false)) return
        prefs.edit().putBoolean(KEY_BATTERY_PROMPTED, true).apply()
        openIgnoreBatteryOptimizations()
    }

    private fun openIgnoreBatteryOptimizations() {
        val directIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        runCatching {
            startActivity(directIntent)
        }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    private companion object {
        const val BATTERY_PREFS = "fluxcharge_ui_prefs"
        const val KEY_BATTERY_PROMPTED = "battery_opt_prompted"
    }
}
