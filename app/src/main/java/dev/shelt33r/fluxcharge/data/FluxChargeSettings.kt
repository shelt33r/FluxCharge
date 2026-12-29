package dev.shelt33r.fluxcharge.data

import dev.shelt33r.fluxcharge.domain.ChargePolicyConfig
import java.util.Locale

enum class AppLanguage(
    val code: String,
    val displayName: String
) {
    RU("ru", "Русский"),
    EN("en", "English");

    companion object {
        fun systemDefault(): AppLanguage {
            val sys = Locale.getDefault().language.lowercase(Locale.ROOT)
            return if (sys.startsWith("ru")) RU else EN
        }

        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: systemDefault()
    }
}

enum class TemplateFontOption(
    val id: String,
    val title: String
) {
    NUNITO_QUICKSAND("nunito_quicksand", "Nunito + Quicksand"),
    GOOGLE_SANS_FLEX("google_sans_flex", "Google Sans Flex"),
    INTER("inter", "Inter"),
    ONEST("onest", "Onest"),
    NUNITO("nunito", "Nunito"),
    SYSTEM("system", "System");

    companion object {
        fun fromId(id: String?): TemplateFontOption =
            entries.firstOrNull { it.id == id } ?: NUNITO_QUICKSAND
    }
}

data class FluxChargeSettings(
    // Appearance & localization
    val language: AppLanguage = AppLanguage.systemDefault(),
    val fontOption: TemplateFontOption = TemplateFontOption.NUNITO_QUICKSAND,
    val oledModeEnabled: Boolean = false,
    val staticBackdropEnabled: Boolean = true,
    val backdropSeedIndex: Int = 0,

    // Charge Limiter
    val chargeLimiterEnabled: Boolean = true,
    val stopLimitPercent: Int = 80,
    val resumeHysteresisPercent: Int = 75,

    // Bypass Charging
    val manualBypassEnabled: Boolean = false,
    val gameBypassEnabled: Boolean = false,
    val gamePackages: Set<String> = emptySet(),
    val thermalBypassEnabled: Boolean = false,
    val thermalBypassThresholdC: Float = 45f,

    // Current Limiter
    val currentLimiterEnabled: Boolean = false,
    val maxChargeCurrentMa: Int = 1000,

    // Voltage Limiter (safe Li-ion ceiling in mV)
    val voltageLimiterEnabled: Boolean = false,
    val maxChargeVoltageMv: Int = 4200,

    // Preferred kernel switch override (null = auto)
    val selectedSwitchPath: String? = null,

    // Smart Alarm Sync
    val smartAlarmSyncEnabled: Boolean = false,
    val alarmTopUpLeadMinutes: Int = 25,
    val alarmHoldPercent: Int = 80
) {
    fun toPolicyConfig(): ChargePolicyConfig = ChargePolicyConfig(
        chargeLimiterEnabled = chargeLimiterEnabled,
        stopLimitPercent = stopLimitPercent,
        resumeHysteresisPercent = resumeHysteresisPercent,
        manualBypassEnabled = manualBypassEnabled,
        gameBypassEnabled = gameBypassEnabled,
        gamePackages = gamePackages,
        thermalBypassEnabled = thermalBypassEnabled,
        thermalBypassThresholdC = thermalBypassThresholdC,
        currentLimiterEnabled = currentLimiterEnabled,
        maxChargeCurrentMa = maxChargeCurrentMa,
        smartAlarmSyncEnabled = smartAlarmSyncEnabled,
        alarmTopUpLeadMinutes = alarmTopUpLeadMinutes,
        alarmHoldPercent = alarmHoldPercent
    )
}

data class CycleHistoryEntry(
    val timestampMs: Long,
    val cycleCount: Int?,
    val healthPercent: Float?,
    val chargeFullMah: Int?,
    val peakTempC: Float
)
