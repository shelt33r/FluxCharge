package dev.shelt33r.fluxcharge.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.shelt33r.fluxcharge.domain.PowerSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

private val Context.fluxChargeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "fluxcharge_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class FluxChargePreferencesRepository(private val context: Context) {

    private val safeData: Flow<Preferences> = context.fluxChargeDataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    val settingsFlow: Flow<FluxChargeSettings> = safeData.map { prefs ->
        val stopLimit = (prefs[KEY_STOP_LIMIT] ?: 80).coerceIn(30, 100)
        val resumeLimit = (prefs[KEY_RESUME_LIMIT] ?: 75).coerceIn(10, (stopLimit - 1).coerceAtLeast(10))
        FluxChargeSettings(
            language = AppLanguage.fromCode(prefs[KEY_LANGUAGE]),
            fontOption = TemplateFontOption.fromId(prefs[KEY_FONT_OPTION]),
            oledModeEnabled = prefs[KEY_OLED_MODE] ?: false,
            staticBackdropEnabled = prefs[KEY_STATIC_BACKDROP] ?: true,
            backdropSeedIndex = (prefs[KEY_BACKDROP_SEED] ?: 0).coerceIn(0, 3),
            chargeLimiterEnabled = prefs[KEY_CHARGE_LIMITER_ENABLED] ?: true,
            stopLimitPercent = stopLimit,
            resumeHysteresisPercent = resumeLimit,
            manualBypassEnabled = prefs[KEY_MANUAL_BYPASS] ?: false,
            gameBypassEnabled = prefs[KEY_GAME_BYPASS_ENABLED] ?: false,
            gamePackages = prefs[KEY_GAME_PACKAGES] ?: emptySet(),
            thermalBypassEnabled = prefs[KEY_THERMAL_BYPASS_ENABLED] ?: false,
            thermalBypassThresholdC = (prefs[KEY_THERMAL_THRESHOLD] ?: 45f).coerceIn(32f, 52f),
            bypassLowBatteryFloorEnabled = prefs[KEY_BYPASS_LOW_BAT_ENABLED] ?: true,
            bypassLowBatteryFloorPercent = (prefs[KEY_BYPASS_LOW_BAT_PERCENT] ?: 15).coerceIn(10, 35),
            adaptiveSourceProfilesEnabled = prefs[KEY_ADAPTIVE_SOURCE_PROFILES] ?: false,
            policyNotificationEnabled = prefs[KEY_POLICY_NOTIFICATION_ENABLED] ?: false,
            startOnBootEnabled = prefs[KEY_START_ON_BOOT] ?: true,
            currentLimiterEnabled = prefs[KEY_CURRENT_LIMITER_ENABLED] ?: false,
            maxChargeCurrentMa = (prefs[KEY_MAX_CURRENT_MA] ?: 1000).coerceIn(300, 5000),
            voltageLimiterEnabled = prefs[KEY_VOLTAGE_LIMITER_ENABLED] ?: false,
            maxChargeVoltageMv = (prefs[KEY_MAX_VOLTAGE_MV] ?: 4200).coerceIn(3900, 4450),
            selectedSwitchPath = prefs[KEY_SELECTED_SWITCH_PATH]?.takeIf { it.isNotBlank() },
            smartAlarmSyncEnabled = prefs[KEY_SMART_ALARM_ENABLED] ?: false,
            alarmTopUpLeadMinutes = (prefs[KEY_ALARM_LEAD_MIN] ?: 25).coerceIn(10, 60),
            alarmHoldPercent = (prefs[KEY_ALARM_HOLD_PERCENT] ?: 80).coerceIn(50, 95)
        )
    }

    val cycleHistoryFlow: Flow<List<CycleHistoryEntry>> = safeData.map { prefs ->
        parseCycleHistory(prefs[KEY_CYCLE_HISTORY_JSON])
    }

    val sessionHistoryFlow: Flow<List<ChargingSessionEntry>> = safeData.map { prefs ->
        parseSessionHistory(prefs[KEY_SESSION_HISTORY_JSON])
    }

    val lastWatchdogResetMsFlow: Flow<Long> = safeData.map { prefs ->
        prefs[KEY_LAST_WATCHDOG_RESET_MS] ?: 0L
    }

    val setupCompletedFlow: Flow<Boolean> = safeData.map { prefs ->
        prefs[KEY_SETUP_COMPLETED] ?: false
    }

    suspend fun setSetupCompleted(completed: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_SETUP_COMPLETED] = completed }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.fluxChargeDataStore.edit { it[KEY_LANGUAGE] = language.code }
    }

    suspend fun setFontOption(fontOption: TemplateFontOption) {
        context.fluxChargeDataStore.edit { it[KEY_FONT_OPTION] = fontOption.id }
    }

    suspend fun setOledModeEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_OLED_MODE] = enabled }
    }

    suspend fun setStaticBackdropEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_STATIC_BACKDROP] = enabled }
    }

    suspend fun setBackdropSeedIndex(index: Int) {
        context.fluxChargeDataStore.edit { it[KEY_BACKDROP_SEED] = index.coerceIn(0, 3) }
    }

    suspend fun setChargeLimiterEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_CHARGE_LIMITER_ENABLED] = enabled }
    }

    suspend fun setStopAndResumeLimits(stopPercent: Int, resumePercent: Int) {
        val stop = stopPercent.coerceIn(30, 100)
        val resume = resumePercent.coerceIn(10, (stop - 1).coerceAtLeast(10))
        context.fluxChargeDataStore.edit {
            it[KEY_STOP_LIMIT] = stop
            it[KEY_RESUME_LIMIT] = resume
        }
    }

    suspend fun setManualBypassEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_MANUAL_BYPASS] = enabled }
    }

    suspend fun setGameBypassEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_GAME_BYPASS_ENABLED] = enabled }
    }

    suspend fun addGamePackage(pkg: String) {
        val cleaned = pkg.trim()
        if (cleaned.isEmpty()) return
        context.fluxChargeDataStore.edit { prefs ->
            val current = prefs[KEY_GAME_PACKAGES] ?: emptySet()
            prefs[KEY_GAME_PACKAGES] = current + cleaned
        }
    }

    suspend fun removeGamePackage(pkg: String) {
        context.fluxChargeDataStore.edit { prefs ->
            val current = prefs[KEY_GAME_PACKAGES] ?: emptySet()
            prefs[KEY_GAME_PACKAGES] = current - pkg
        }
    }

    suspend fun setThermalBypassEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_THERMAL_BYPASS_ENABLED] = enabled }
    }

    suspend fun setThermalBypassThresholdC(tempC: Float) {
        context.fluxChargeDataStore.edit { it[KEY_THERMAL_THRESHOLD] = tempC.coerceIn(32f, 52f) }
    }

    suspend fun setBypassLowBatteryFloorEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_BYPASS_LOW_BAT_ENABLED] = enabled }
    }

    suspend fun setBypassLowBatteryFloorPercent(percent: Int) {
        context.fluxChargeDataStore.edit { it[KEY_BYPASS_LOW_BAT_PERCENT] = percent.coerceIn(10, 35) }
    }

    suspend fun setAdaptiveSourceProfilesEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_ADAPTIVE_SOURCE_PROFILES] = enabled }
    }

    suspend fun setPolicyNotificationEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_POLICY_NOTIFICATION_ENABLED] = enabled }
    }

    suspend fun setStartOnBootEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_START_ON_BOOT] = enabled }
    }

    suspend fun setCurrentLimiterEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_CURRENT_LIMITER_ENABLED] = enabled }
    }

    suspend fun setMaxChargeCurrentMa(ma: Int) {
        context.fluxChargeDataStore.edit { it[KEY_MAX_CURRENT_MA] = ma.coerceIn(300, 5000) }
    }

    suspend fun setVoltageLimiterEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_VOLTAGE_LIMITER_ENABLED] = enabled }
    }

    suspend fun setMaxChargeVoltageMv(mv: Int) {
        context.fluxChargeDataStore.edit { it[KEY_MAX_VOLTAGE_MV] = mv.coerceIn(3900, 4450) }
    }

    suspend fun setSelectedSwitchPath(path: String?) {
        context.fluxChargeDataStore.edit { prefs ->
            if (path.isNullOrBlank()) prefs.remove(KEY_SELECTED_SWITCH_PATH)
            else prefs[KEY_SELECTED_SWITCH_PATH] = path.trim()
        }
    }

    suspend fun setSmartAlarmSyncEnabled(enabled: Boolean) {
        context.fluxChargeDataStore.edit { it[KEY_SMART_ALARM_ENABLED] = enabled }
    }

    suspend fun setAlarmTopUpLeadMinutes(minutes: Int) {
        context.fluxChargeDataStore.edit { it[KEY_ALARM_LEAD_MIN] = minutes.coerceIn(10, 60) }
    }

    suspend fun setAlarmHoldPercent(percent: Int) {
        context.fluxChargeDataStore.edit { it[KEY_ALARM_HOLD_PERCENT] = percent.coerceIn(50, 95) }
    }

    suspend fun recordWatchdogReset(timestampMs: Long) {
        context.fluxChargeDataStore.edit { it[KEY_LAST_WATCHDOG_RESET_MS] = timestampMs }
    }

    suspend fun appendCycleHistory(entry: CycleHistoryEntry) {
        context.fluxChargeDataStore.edit { prefs ->
            val current = parseCycleHistory(prefs[KEY_CYCLE_HISTORY_JSON]).toMutableList()
            current.add(0, entry)
            val trimmed = current.take(MAX_HISTORY_ENTRIES)
            prefs[KEY_CYCLE_HISTORY_JSON] = serializeCycleHistory(trimmed)
        }
    }

    suspend fun clearCycleHistory() {
        context.fluxChargeDataStore.edit { it.remove(KEY_CYCLE_HISTORY_JSON) }
    }

    suspend fun appendSessionHistory(entry: ChargingSessionEntry) {
        context.fluxChargeDataStore.edit { prefs ->
            val current = parseSessionHistory(prefs[KEY_SESSION_HISTORY_JSON]).toMutableList()
            current.add(0, entry)
            val trimmed = current.take(MAX_SESSION_ENTRIES)
            prefs[KEY_SESSION_HISTORY_JSON] = serializeSessionHistory(trimmed)
        }
    }

    suspend fun clearSessionHistory() {
        context.fluxChargeDataStore.edit { it.remove(KEY_SESSION_HISTORY_JSON) }
    }

    suspend fun applyImportedSettings(settings: FluxChargeSettings) {
        val stop = settings.stopLimitPercent.coerceIn(30, 100)
        val resume = settings.resumeHysteresisPercent.coerceIn(10, (stop - 1).coerceAtLeast(10))
        context.fluxChargeDataStore.edit { prefs ->
            prefs[KEY_LANGUAGE] = settings.language.code
            prefs[KEY_FONT_OPTION] = settings.fontOption.id
            prefs[KEY_OLED_MODE] = settings.oledModeEnabled
            prefs[KEY_STATIC_BACKDROP] = settings.staticBackdropEnabled
            prefs[KEY_BACKDROP_SEED] = settings.backdropSeedIndex.coerceIn(0, 3)
            prefs[KEY_CHARGE_LIMITER_ENABLED] = settings.chargeLimiterEnabled
            prefs[KEY_STOP_LIMIT] = stop
            prefs[KEY_RESUME_LIMIT] = resume
            prefs[KEY_MANUAL_BYPASS] = settings.manualBypassEnabled
            prefs[KEY_GAME_BYPASS_ENABLED] = settings.gameBypassEnabled
            prefs[KEY_GAME_PACKAGES] = settings.gamePackages
            prefs[KEY_THERMAL_BYPASS_ENABLED] = settings.thermalBypassEnabled
            prefs[KEY_THERMAL_THRESHOLD] = settings.thermalBypassThresholdC.coerceIn(32f, 52f)
            prefs[KEY_BYPASS_LOW_BAT_ENABLED] = settings.bypassLowBatteryFloorEnabled
            prefs[KEY_BYPASS_LOW_BAT_PERCENT] = settings.bypassLowBatteryFloorPercent.coerceIn(10, 35)
            prefs[KEY_ADAPTIVE_SOURCE_PROFILES] = settings.adaptiveSourceProfilesEnabled
            prefs[KEY_POLICY_NOTIFICATION_ENABLED] = settings.policyNotificationEnabled
            prefs[KEY_START_ON_BOOT] = settings.startOnBootEnabled
            prefs[KEY_CURRENT_LIMITER_ENABLED] = settings.currentLimiterEnabled
            prefs[KEY_MAX_CURRENT_MA] = settings.maxChargeCurrentMa.coerceIn(300, 5000)
            prefs[KEY_VOLTAGE_LIMITER_ENABLED] = settings.voltageLimiterEnabled
            prefs[KEY_MAX_VOLTAGE_MV] = settings.maxChargeVoltageMv.coerceIn(3900, 4450)
            if (settings.selectedSwitchPath.isNullOrBlank()) {
                prefs.remove(KEY_SELECTED_SWITCH_PATH)
            } else {
                prefs[KEY_SELECTED_SWITCH_PATH] = settings.selectedSwitchPath.trim()
            }
            prefs[KEY_SMART_ALARM_ENABLED] = settings.smartAlarmSyncEnabled
            prefs[KEY_ALARM_LEAD_MIN] = settings.alarmTopUpLeadMinutes.coerceIn(10, 60)
            prefs[KEY_ALARM_HOLD_PERCENT] = settings.alarmHoldPercent.coerceIn(50, 95)
        }
    }

    private fun parseCycleHistory(raw: String?): List<CycleHistoryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        CycleHistoryEntry(
                            timestampMs = obj.optLong("timestampMs", 0L),
                            cycleCount = if (obj.has("cycleCount") && !obj.isNull("cycleCount")) {
                                obj.optInt("cycleCount")
                            } else {
                                null
                            },
                            healthPercent = if (obj.has("healthPercent") && !obj.isNull("healthPercent")) {
                                obj.optDouble("healthPercent").toFloat()
                            } else {
                                null
                            },
                            chargeFullMah = if (obj.has("chargeFullMah") && !obj.isNull("chargeFullMah")) {
                                obj.optInt("chargeFullMah")
                            } else {
                                null
                            },
                            peakTempC = obj.optDouble("peakTempC", 0.0).toFloat()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeCycleHistory(entries: List<CycleHistoryEntry>): String {
        val arr = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
            obj.put("timestampMs", entry.timestampMs)
            obj.put("cycleCount", entry.cycleCount ?: JSONObject.NULL)
            obj.put("healthPercent", entry.healthPercent?.toDouble() ?: JSONObject.NULL)
            obj.put("chargeFullMah", entry.chargeFullMah ?: JSONObject.NULL)
            obj.put("peakTempC", entry.peakTempC.toDouble())
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun parseSessionHistory(raw: String?): List<ChargingSessionEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val srcName = obj.optString("powerSource", PowerSource.NONE.name)
                    val src = PowerSource.entries.firstOrNull { it.name == srcName } ?: PowerSource.NONE
                    add(
                        ChargingSessionEntry(
                            startEpochMs = obj.optLong("startEpochMs", 0L),
                            endEpochMs = obj.optLong("endEpochMs", 0L),
                            startPercent = obj.optInt("startPercent", 0),
                            endPercent = obj.optInt("endPercent", 0),
                            peakWatts = obj.optDouble("peakWatts", 0.0).toFloat(),
                            peakTempC = obj.optDouble("peakTempC", 0.0).toFloat(),
                            thermalBypassTriggers = obj.optInt("thermalBypassTriggers", 0),
                            powerSource = src
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeSessionHistory(entries: List<ChargingSessionEntry>): String {
        val arr = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
            obj.put("startEpochMs", entry.startEpochMs)
            obj.put("endEpochMs", entry.endEpochMs)
            obj.put("startPercent", entry.startPercent)
            obj.put("endPercent", entry.endPercent)
            obj.put("peakWatts", entry.peakWatts.toDouble())
            obj.put("peakTempC", entry.peakTempC.toDouble())
            obj.put("thermalBypassTriggers", entry.thermalBypassTriggers)
            obj.put("powerSource", entry.powerSource.name)
            arr.put(obj)
        }
        return arr.toString()
    }

    private companion object {
        const val MAX_HISTORY_ENTRIES = 60
        const val MAX_SESSION_ENTRIES = 30

        val KEY_LANGUAGE = stringPreferencesKey("language")
        val KEY_FONT_OPTION = stringPreferencesKey("font_option")
        val KEY_OLED_MODE = booleanPreferencesKey("oled_mode_enabled")
        val KEY_STATIC_BACKDROP = booleanPreferencesKey("static_backdrop_enabled")
        val KEY_BACKDROP_SEED = intPreferencesKey("backdrop_seed_index")

        val KEY_CHARGE_LIMITER_ENABLED = booleanPreferencesKey("charge_limiter_enabled")
        val KEY_STOP_LIMIT = intPreferencesKey("stop_limit_percent")
        val KEY_RESUME_LIMIT = intPreferencesKey("resume_hysteresis_percent")

        val KEY_MANUAL_BYPASS = booleanPreferencesKey("manual_bypass_enabled")
        val KEY_GAME_BYPASS_ENABLED = booleanPreferencesKey("game_bypass_enabled")
        val KEY_GAME_PACKAGES = stringSetPreferencesKey("game_packages")
        val KEY_THERMAL_BYPASS_ENABLED = booleanPreferencesKey("thermal_bypass_enabled")
        val KEY_THERMAL_THRESHOLD = floatPreferencesKey("thermal_bypass_threshold_c")
        val KEY_BYPASS_LOW_BAT_ENABLED = booleanPreferencesKey("bypass_low_bat_enabled")
        val KEY_BYPASS_LOW_BAT_PERCENT = intPreferencesKey("bypass_low_bat_percent")
        val KEY_ADAPTIVE_SOURCE_PROFILES = booleanPreferencesKey("adaptive_source_profiles")
        val KEY_POLICY_NOTIFICATION_ENABLED = booleanPreferencesKey("policy_notification_enabled")
        val KEY_START_ON_BOOT = booleanPreferencesKey("start_on_boot_enabled")

        val KEY_CURRENT_LIMITER_ENABLED = booleanPreferencesKey("current_limiter_enabled")
        val KEY_MAX_CURRENT_MA = intPreferencesKey("max_charge_current_ma")
        val KEY_VOLTAGE_LIMITER_ENABLED = booleanPreferencesKey("voltage_limiter_enabled")
        val KEY_MAX_VOLTAGE_MV = intPreferencesKey("max_charge_voltage_mv")
        val KEY_SELECTED_SWITCH_PATH = stringPreferencesKey("selected_switch_path")

        val KEY_SMART_ALARM_ENABLED = booleanPreferencesKey("smart_alarm_sync_enabled")
        val KEY_ALARM_LEAD_MIN = intPreferencesKey("alarm_top_up_lead_minutes")
        val KEY_ALARM_HOLD_PERCENT = intPreferencesKey("alarm_hold_percent")

        val KEY_CYCLE_HISTORY_JSON = stringPreferencesKey("cycle_history_json")
        val KEY_SESSION_HISTORY_JSON = stringPreferencesKey("session_history_json")
        val KEY_LAST_WATCHDOG_RESET_MS = longPreferencesKey("last_watchdog_reset_ms")
        val KEY_SETUP_COMPLETED = booleanPreferencesKey("setup_completed")
    }
}
