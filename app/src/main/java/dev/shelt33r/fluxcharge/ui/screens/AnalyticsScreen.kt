package dev.shelt33r.fluxcharge.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shelt33r.fluxcharge.R
import dev.shelt33r.fluxcharge.data.ChargingSessionEntry
import dev.shelt33r.fluxcharge.data.CycleHistoryEntry
import dev.shelt33r.fluxcharge.data.FluxChargeSettings
import dev.shelt33r.fluxcharge.domain.AlarmSyncPhase
import dev.shelt33r.fluxcharge.domain.AlarmSyncStatus
import dev.shelt33r.fluxcharge.domain.BatteryHealthStats
import dev.shelt33r.fluxcharge.domain.PowerSource
import dev.shelt33r.fluxcharge.system.BatteryTelemetry
import dev.shelt33r.fluxcharge.ui.components.CapsuleBadge
import dev.shelt33r.fluxcharge.ui.components.SectionHeader
import dev.shelt33r.fluxcharge.ui.components.SoftCard
import dev.shelt33r.fluxcharge.ui.theme.TemplateTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AnalyticsScreen(
    healthStats: BatteryHealthStats,
    alarmSyncStatus: AlarmSyncStatus,
    settings: FluxChargeSettings,
    telemetry: BatteryTelemetry,
    cycleHistory: List<CycleHistoryEntry>,
    sessionHistory: List<ChargingSessionEntry>,
    onRefreshHealth: () -> Unit,
    onSaveSnapshot: () -> Unit,
    onClearHistory: () -> Unit,
    onClearSessions: () -> Unit,
    contentPadding: PaddingValues
) {
    val unavailable = stringResource(R.string.value_unavailable)
    val dateFormatter = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
    val timeFormatter = SimpleDateFormat("HH:mm (dd.MM)", Locale.getDefault())

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Battery Health Card (charge_full vs charge_full_design)
        item {
            SoftCard {
                val healthBadge = healthStats.healthPercent?.let {
                    String.format(Locale.US, "%.1f%%", it)
                } ?: unavailable
                SectionHeader(
                    title = stringResource(R.string.section_battery_health),
                    trailing = {
                        CapsuleBadge(
                            text = healthBadge,
                            dotColor = when {
                                (healthStats.healthPercent ?: 0f) >= 85f -> TemplateTheme.StatusGreen
                                (healthStats.healthPercent ?: 0f) >= 70f -> TemplateTheme.StatusAmber
                                healthStats.healthPercent != null -> TemplateTheme.Accent
                                else -> TemplateTheme.SecondaryText
                            }
                        )
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))

                val progress = ((healthStats.healthPercent ?: 0f) / 100f).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                    color = if ((healthStats.healthPercent ?: 0f) >= 80f) {
                        TemplateTheme.StatusGreen
                    } else {
                        TemplateTheme.StatusAmber
                    },
                    trackColor = TemplateTheme.PillBackground
                )

                Spacer(modifier = Modifier.height(14.dp))
                HealthRow(
                    label = stringResource(R.string.health_full_label),
                    value = healthStats.chargeFullMah?.let {
                        "$it ${stringResource(R.string.unit_mah)}"
                    } ?: unavailable
                )
                HealthRow(
                    label = stringResource(R.string.health_design_label),
                    value = healthStats.chargeFullDesignMah?.let {
                        "$it ${stringResource(R.string.unit_mah)}"
                    } ?: unavailable
                )
                HealthRow(
                    label = stringResource(R.string.health_wear_label),
                    value = healthStats.wearPercent?.let {
                        String.format(Locale.US, "%.1f%%", it)
                    } ?: unavailable
                )
                HealthRow(
                    label = stringResource(R.string.health_cycles_label),
                    value = healthStats.cycleCount?.toString() ?: unavailable
                )

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRefreshHealth,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.btn_refresh), fontSize = 13.sp)
                    }
                    Button(
                        onClick = onSaveSnapshot,
                        colors = ButtonDefaults.buttonColors(containerColor = TemplateTheme.Accent),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.btn_save_snapshot), fontSize = 13.sp)
                    }
                }
            }
        }

        // Smart Alarm Sync Status Card
        item {
            SoftCard {
                val phaseRes = when (alarmSyncStatus.phase) {
                    AlarmSyncPhase.NO_ALARM -> R.string.alarm_phase_no_alarm
                    AlarmSyncPhase.TOO_FAR -> R.string.alarm_phase_too_far
                    AlarmSyncPhase.HOLD_AT_LIMIT -> R.string.alarm_phase_hold
                    AlarmSyncPhase.TOP_UP_WINDOW -> R.string.alarm_phase_top_up
                    AlarmSyncPhase.ALARM_PASSED -> R.string.alarm_phase_passed
                }
                SectionHeader(
                    title = stringResource(R.string.section_alarm_sync),
                    trailing = {
                        CapsuleBadge(
                            text = if (settings.smartAlarmSyncEnabled) "ON" else "OFF",
                            dotColor = if (settings.smartAlarmSyncEnabled) {
                                TemplateTheme.StatusGreen
                            } else {
                                TemplateTheme.SecondaryText
                            }
                        )
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        R.string.alarm_sync_desc,
                        settings.alarmHoldPercent,
                        settings.alarmTopUpLeadMinutes
                    ),
                    style = TemplateTheme.CardSubtitleStyle
                )
                Spacer(modifier = Modifier.height(10.dp))
                HealthRow(
                    label = stringResource(R.string.alarm_next_label),
                    value = telemetry.nextAlarmEpochMs?.let { timeFormatter.format(Date(it)) } ?: unavailable
                )
                HealthRow(
                    label = stringResource(R.string.alarm_topup_label),
                    value = alarmSyncStatus.topUpStartEpochMs?.let { timeFormatter.format(Date(it)) } ?: unavailable
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(phaseRes),
                    style = TemplateTheme.TechMonoStyle.copy(
                        color = if (alarmSyncStatus.phase == AlarmSyncPhase.TOP_UP_WINDOW) {
                            TemplateTheme.StatusGreen
                        } else {
                            TemplateTheme.SecondaryText
                        }
                    )
                )
            }
        }

        // Cycle History Header
        item {
            SoftCard {
                SectionHeader(
                    title = stringResource(R.string.section_cycle_history),
                    trailing = {
                        if (cycleHistory.isNotEmpty()) {
                            TextButton(onClick = onClearHistory) {
                                Text(stringResource(R.string.btn_clear_history), fontSize = 12.sp)
                            }
                        }
                    }
                )
                if (cycleHistory.isEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.history_empty),
                        style = TemplateTheme.CardSubtitleStyle
                    )
                }
            }
        }

        items(cycleHistory, key = { it.timestampMs }) { entry ->
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = dateFormatter.format(Date(entry.timestampMs)),
                            style = TemplateTheme.TechMonoStyle.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TemplateTheme.PrimaryText
                            )
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val cyclesText = entry.cycleCount?.toString() ?: unavailable
                        val capText = entry.chargeFullMah?.let { "$it ${stringResource(R.string.unit_mah)}" } ?: unavailable
                        Text(
                            text = "${stringResource(R.string.history_cycles_format, cyclesText)} • $capText",
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = entry.healthPercent?.let {
                                String.format(Locale.US, "%.1f%%", it)
                            } ?: unavailable,
                            style = TemplateTheme.TechMonoStyle.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = TemplateTheme.StatusGreen
                            )
                        )
                        Text(
                            text = "${String.format(Locale.US, "%.1f", entry.peakTempC)}°C",
                            style = TemplateTheme.TechMonoStyle.copy(
                                fontSize = 11.sp,
                                color = TemplateTheme.TertiaryText
                            )
                        )
                    }
                }
            }
        }

        // Charging Sessions Card (Zero-Overhead event-driven log)
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SoftCard {
                SectionHeader(
                    title = stringResource(R.string.section_charging_sessions),
                    trailing = {
                        if (sessionHistory.isNotEmpty()) {
                            TextButton(onClick = onClearSessions) {
                                Text(
                                    text = stringResource(R.string.btn_clear_history),
                                    color = TemplateTheme.Accent,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                )
                if (sessionHistory.isEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.sessions_empty),
                        style = TemplateTheme.CardSubtitleStyle
                    )
                }
            }
        }

        items(sessionHistory, key = { "sess_${it.startEpochMs}" }) { session ->
            SoftCard {
                val srcLabel = when (session.powerSource) {
                    PowerSource.AC -> "AC"
                    PowerSource.USB -> "USB"
                    PowerSource.WIRELESS -> "Wireless"
                    PowerSource.NONE -> "—"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${dateFormatter.format(Date(session.startEpochMs))} • ${session.durationMinutes}m",
                            style = TemplateTheme.TechMonoStyle.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TemplateTheme.PrimaryText
                            )
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${session.startPercent}% → ${session.endPercent}% • $srcLabel • Thermal: ${session.thermalBypassTriggers}",
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = String.format(Locale.US, "%.1f W", session.peakWatts),
                            style = TemplateTheme.TechMonoStyle.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = TemplateTheme.StatusGreen
                            )
                        )
                        Text(
                            text = "${String.format(Locale.US, "%.1f", session.peakTempC)}°C",
                            style = TemplateTheme.TechMonoStyle.copy(
                                fontSize = 11.sp,
                                color = TemplateTheme.TertiaryText
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = TemplateTheme.SecondaryText
        )
        Text(
            text = value,
            style = TemplateTheme.TechMonoStyle.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = TemplateTheme.PrimaryText
            )
        )
    }
    HorizontalDivider(color = TemplateTheme.DividerColor)
}
