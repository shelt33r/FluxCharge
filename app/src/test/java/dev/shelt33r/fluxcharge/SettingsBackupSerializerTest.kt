package dev.shelt33r.fluxcharge

import dev.shelt33r.fluxcharge.data.AppLanguage
import dev.shelt33r.fluxcharge.data.FluxChargeSettings
import dev.shelt33r.fluxcharge.data.SettingsBackupSerializer
import dev.shelt33r.fluxcharge.data.TemplateFontOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupSerializerTest {

    @Test
    fun exportAndImportRoundTripPreservesFluxChargeSettings() {
        val original = FluxChargeSettings(
            language = AppLanguage.EN,
            fontOption = TemplateFontOption.INTER,
            oledModeEnabled = true,
            staticBackdropEnabled = false,
            backdropSeedIndex = 2,
            chargeLimiterEnabled = true,
            stopLimitPercent = 85,
            resumeHysteresisPercent = 78,
            manualBypassEnabled = true,
            gameBypassEnabled = true,
            gamePackages = setOf("com.game.alpha", "com.game.beta"),
            thermalBypassEnabled = true,
            thermalBypassThresholdC = 41.5f,
            currentLimiterEnabled = true,
            maxChargeCurrentMa = 1400,
            smartAlarmSyncEnabled = true,
            alarmTopUpLeadMinutes = 30,
            alarmHoldPercent = 80
        )

        val json = SettingsBackupSerializer.exportToJson(original)
        val restored = SettingsBackupSerializer.importFromJson(json)

        assertTrue(restored.isSuccess)
        assertEquals(original, restored.getOrThrow())
    }

    @Test
    fun importRejectsUnsupportedSchemaVersion() {
        val result = SettingsBackupSerializer.importFromJson("""{"schemaVersion": 99}""")
        assertTrue(result.isFailure)
    }
}
