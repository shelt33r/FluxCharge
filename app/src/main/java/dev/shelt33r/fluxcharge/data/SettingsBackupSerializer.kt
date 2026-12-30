package dev.shelt33r.fluxcharge.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure JSON serializer for exporting and importing [FluxChargeSettings].
 * Uses Android's built-in `org.json.JSONObject` with explicit schema versioning.
 */
object SettingsBackupSerializer {

    private const val SCHEMA_VERSION = 1

    fun exportToJson(settings: FluxChargeSettings): String {
        val root = JSONObject()
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("language", settings.language.code)
        root.put("fontOption", settings.fontOption.id)
        root.put("oledModeEnabled", settings.oledModeEnabled)
        root.put("staticBackdropEnabled", settings.staticBackdropEnabled)
        root.put("backdropSeedIndex", settings.backdropSeedIndex.coerceIn(0, 3))

        root.put("chargeLimiterEnabled", settings.chargeLimiterEnabled)
        root.put("stopLimitPercent", settings.stopLimitPercent)
        root.put("resumeHysteresisPercent", settings.resumeHysteresisPercent)

        root.put("manualBypassEnabled", settings.manualBypassEnabled)
        root.put("gameBypassEnabled", settings.gameBypassEnabled)
        val gamesArray = JSONArray()
        settings.gamePackages.sorted().forEach { gamesArray.put(it) }
        root.put("gamePackages", gamesArray)
        root.put("thermalBypassEnabled", settings.thermalBypassEnabled)
        root.put("thermalBypassThresholdC", settings.thermalBypassThresholdC.toDouble())
        root.put("bypassLowBatteryFloorEnabled", settings.bypassLowBatteryFloorEnabled)
        root.put("bypassLowBatteryFloorPercent", settings.bypassLowBatteryFloorPercent)
        root.put("adaptiveSourceProfilesEnabled", settings.adaptiveSourceProfilesEnabled)
        root.put("policyNotificationEnabled", settings.policyNotificationEnabled)
        root.put("startOnBootEnabled", settings.startOnBootEnabled)

        root.put("currentLimiterEnabled", settings.currentLimiterEnabled)
        root.put("maxChargeCurrentMa", settings.maxChargeCurrentMa)
        root.put("voltageLimiterEnabled", settings.voltageLimiterEnabled)
        root.put("maxChargeVoltageMv", settings.maxChargeVoltageMv)
        if (!settings.selectedSwitchPath.isNullOrBlank()) {
            root.put("selectedSwitchPath", settings.selectedSwitchPath)
        }

        root.put("smartAlarmSyncEnabled", settings.smartAlarmSyncEnabled)
        root.put("alarmTopUpLeadMinutes", settings.alarmTopUpLeadMinutes)
        root.put("alarmHoldPercent", settings.alarmHoldPercent)
        return root.toString(2)
    }

    fun importFromJson(rawJson: String): Result<FluxChargeSettings> = runCatching {
        val root = JSONObject(rawJson)
        val version = root.optInt("schemaVersion", -1)
        require(version == SCHEMA_VERSION) { "Unsupported backup schema version: $version" }

        val gamesSet = buildSet {
            val arr = root.optJSONArray("gamePackages")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i).trim()
                    if (pkg.isNotEmpty()) add(pkg)
                }
            }
        }

        val stopLimit = root.optInt("stopLimitPercent", 80).coerceIn(30, 100)
        val resumeLimit = root.optInt("resumeHysteresisPercent", 75)
            .coerceIn(10, (stopLimit - 1).coerceAtLeast(10))

        FluxChargeSettings(
            language = AppLanguage.fromCode(root.optString("language").takeIf { it.isNotBlank() }),
            fontOption = TemplateFontOption.fromId(root.optString("fontOption").takeIf { it.isNotBlank() }),
            oledModeEnabled = root.optBoolean("oledModeEnabled", false),
            staticBackdropEnabled = root.optBoolean("staticBackdropEnabled", true),
            backdropSeedIndex = root.optInt("backdropSeedIndex", 0).coerceIn(0, 3),
            chargeLimiterEnabled = root.optBoolean("chargeLimiterEnabled", true),
            stopLimitPercent = stopLimit,
            resumeHysteresisPercent = resumeLimit,
            manualBypassEnabled = root.optBoolean("manualBypassEnabled", false),
            gameBypassEnabled = root.optBoolean("gameBypassEnabled", false),
            gamePackages = gamesSet,
            thermalBypassEnabled = root.optBoolean("thermalBypassEnabled", false),
            thermalBypassThresholdC = root.optDouble("thermalBypassThresholdC", 45.0).toFloat().coerceIn(32f, 52f),
            bypassLowBatteryFloorEnabled = root.optBoolean("bypassLowBatteryFloorEnabled", true),
            bypassLowBatteryFloorPercent = root.optInt("bypassLowBatteryFloorPercent", 15).coerceIn(10, 35),
            adaptiveSourceProfilesEnabled = root.optBoolean("adaptiveSourceProfilesEnabled", false),
            policyNotificationEnabled = root.optBoolean("policyNotificationEnabled", false),
            startOnBootEnabled = root.optBoolean("startOnBootEnabled", true),
            currentLimiterEnabled = root.optBoolean("currentLimiterEnabled", false),
            maxChargeCurrentMa = root.optInt("maxChargeCurrentMa", 1000).coerceIn(300, 5000),
            voltageLimiterEnabled = root.optBoolean("voltageLimiterEnabled", false),
            maxChargeVoltageMv = root.optInt("maxChargeVoltageMv", 4200).coerceIn(3900, 4450),
            selectedSwitchPath = root.optString("selectedSwitchPath").takeIf { it.isNotBlank() },
            smartAlarmSyncEnabled = root.optBoolean("smartAlarmSyncEnabled", false),
            alarmTopUpLeadMinutes = root.optInt("alarmTopUpLeadMinutes", 25).coerceIn(10, 60),
            alarmHoldPercent = root.optInt("alarmHoldPercent", 80).coerceIn(50, 95)
        )
    }
}
