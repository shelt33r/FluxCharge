package dev.shelt33r.fluxcharge.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import dev.shelt33r.fluxcharge.ui.icons.AppIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shelt33r.fluxcharge.R
import dev.shelt33r.fluxcharge.data.FluxChargeSettings
import dev.shelt33r.fluxcharge.domain.ChargeAction
import dev.shelt33r.fluxcharge.domain.ChargeDecision
import dev.shelt33r.fluxcharge.system.BatteryTelemetry
import dev.shelt33r.fluxcharge.system.TrackerBackend
import dev.shelt33r.fluxcharge.ui.components.CapsuleBadge
import dev.shelt33r.fluxcharge.ui.components.SectionHeader
import dev.shelt33r.fluxcharge.ui.components.SoftCard
import dev.shelt33r.fluxcharge.ui.theme.TemplateTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    telemetry: BatteryTelemetry,
    settings: FluxChargeSettings,
    activeDecision: ChargeDecision,
    canControlCharging: Boolean,
    canLimitCurrent: Boolean,
    canLimitVoltage: Boolean,
    detectedMaxCurrentMa: Int?,
    trackerRunning: Boolean,
    trackerBackend: TrackerBackend,
    foregroundPackage: String?,
    lastWatchdogResetMs: Long,
    lastControlLog: String,
    onToggleChargeLimiter: (Boolean) -> Unit,
    onChangeLimits: (Int, Int) -> Unit,
    onToggleManualBypass: (Boolean) -> Unit,
    onToggleGameBypass: (Boolean) -> Unit,
    onToggleTracker: () -> Unit,
    onAddGamePackage: (String) -> Unit,
    onRemoveGamePackage: (String) -> Unit,
    onToggleThermalBypass: (Boolean) -> Unit,
    onChangeThermalThreshold: (Float) -> Unit,
    onToggleBypassLowBatteryFloor: (Boolean) -> Unit,
    onChangeBypassLowBatteryFloor: (Int) -> Unit,
    onToggleAdaptiveSourceProfiles: (Boolean) -> Unit,
    onToggleCurrentLimiter: (Boolean) -> Unit,
    onChangeMaxCurrent: (Int) -> Unit,
    onToggleVoltageLimiter: (Boolean) -> Unit,
    onChangeMaxVoltage: (Int) -> Unit,
    onEmergencyReset: () -> Unit,
    contentPadding: PaddingValues
) {
    var gamePkgInput by rememberSaveable { mutableStateOf("") }
    var draftStopLimit by remember { mutableIntStateOf(settings.stopLimitPercent) }
    var draftResumeLimit by remember { mutableIntStateOf(settings.resumeHysteresisPercent) }
    var draftThermalThreshold by remember { mutableFloatStateOf(settings.thermalBypassThresholdC) }
    var draftLowBatFloor by remember { mutableIntStateOf(settings.bypassLowBatteryFloorPercent) }
    var draftMaxCurrentMa by remember { mutableIntStateOf(settings.maxChargeCurrentMa) }
    var draftMaxVoltageMv by remember { mutableIntStateOf(settings.maxChargeVoltageMv) }

    LaunchedEffect(settings.stopLimitPercent) { draftStopLimit = settings.stopLimitPercent }
    LaunchedEffect(settings.resumeHysteresisPercent) { draftResumeLimit = settings.resumeHysteresisPercent }
    LaunchedEffect(settings.thermalBypassThresholdC) { draftThermalThreshold = settings.thermalBypassThresholdC }
    LaunchedEffect(settings.bypassLowBatteryFloorPercent) { draftLowBatFloor = settings.bypassLowBatteryFloorPercent }
    LaunchedEffect(settings.maxChargeCurrentMa) { draftMaxCurrentMa = settings.maxChargeCurrentMa }
    LaunchedEffect(settings.maxChargeVoltageMv) { draftMaxVoltageMv = settings.maxChargeVoltageMv }

    val actionLabelRes = when (activeDecision.action) {
        ChargeAction.NORMAL_CHARGE -> R.string.action_normal
        ChargeAction.PAUSE_CHARGE_LIMIT -> R.string.action_pause_limit
        ChargeAction.BYPASS_MANUAL -> R.string.action_bypass_manual
        ChargeAction.BYPASS_GAME -> R.string.action_bypass_game
        ChargeAction.BYPASS_THERMAL -> R.string.action_bypass_thermal
        ChargeAction.EMERGENCY_THERMAL -> R.string.action_emergency_thermal
        ChargeAction.LOW_BATTERY_SAFETY -> R.string.action_low_battery_safety
        ChargeAction.ALARM_HOLD -> R.string.action_alarm_hold
        ChargeAction.ALARM_TOP_UP -> R.string.action_alarm_top_up
    }

    val statusColor = when {
        activeDecision.enableBypass -> TemplateTheme.StatusAmber
        !activeDecision.allowCharging -> TemplateTheme.Accent
        telemetry.isPluggedIn -> TemplateTheme.StatusGreen
        else -> TemplateTheme.SecondaryText
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live Telemetry Card
        item {
            SoftCard {
                SectionHeader(
                    title = stringResource(R.string.section_telemetry),
                    trailing = {
                        CapsuleBadge(
                            text = stringResource(actionLabelRes),
                            dotColor = statusColor,
                            contentColor = TemplateTheme.PrimaryText
                        )
                    }
                )
                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = "${telemetry.levelPercent}%",
                        style = TemplateTheme.TechMonoStyle.copy(
                            fontSize = 42.sp,
                            fontWeight = FontWeight.Bold,
                            color = TemplateTheme.PrimaryText
                        )
                    )
                    Text(
                        text = stringResource(
                            if (telemetry.isPluggedIn) R.string.status_plugged else R.string.status_unplugged
                        ),
                        style = TemplateTheme.CardSubtitleStyle
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (telemetry.levelPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                    color = statusColor,
                    trackColor = TemplateTheme.PillBackground
                )

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricTile(
                        label = stringResource(R.string.metric_current),
                        value = "${telemetry.currentMa} ${stringResource(R.string.unit_ma)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = stringResource(R.string.metric_voltage),
                        value = "${telemetry.voltageMv} ${stringResource(R.string.unit_mv)}",
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricTile(
                        label = stringResource(R.string.metric_power),
                        value = "${String.format(Locale.US, "%.2f", telemetry.powerWatts)} ${stringResource(R.string.unit_w)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = stringResource(R.string.metric_temp),
                        value = "${String.format(Locale.US, "%.1f", telemetry.temperatureC)} ${stringResource(R.string.unit_c)}",
                        modifier = Modifier.weight(1f)
                    )
                }

                if (!canControlCharging && (!activeDecision.allowCharging || activeDecision.enableBypass)) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.warning_not_applied_no_root),
                        style = TemplateTheme.CardSubtitleStyle.copy(
                            color = TemplateTheme.StatusAmber,
                            fontSize = 12.sp
                        )
                    )
                }

                if (lastControlLog.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = lastControlLog,
                        style = TemplateTheme.TechMonoStyle.copy(
                            fontSize = 11.sp,
                            color = TemplateTheme.TertiaryText
                        )
                    )
                }
            }
        }

        // Charge Limiter Card
        item {
            val allowChargeLimitEdit = !telemetry.isPluggedIn
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.section_charge_limiter),
                            style = TemplateTheme.SectionTitleStyle
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.charge_limiter_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.chargeLimiterEnabled,
                        onCheckedChange = onToggleChargeLimiter,
                        enabled = allowChargeLimitEdit,
                        colors = switchColors()
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.stop_limit_label, draftStopLimit),
                    style = TemplateTheme.TechMonoStyle.copy(color = TemplateTheme.PrimaryText)
                )
                Slider(
                    value = draftStopLimit.toFloat(),
                    onValueChange = { v ->
                        val stop = v.roundToInt()
                        draftStopLimit = stop
                        draftResumeLimit = draftResumeLimit.coerceAtMost(stop - 1)
                    },
                    onValueChangeFinished = {
                        onChangeLimits(draftStopLimit, draftResumeLimit)
                    },
                    valueRange = 40f..100f,
                    steps = 59,
                    enabled = settings.chargeLimiterEnabled && allowChargeLimitEdit,
                    colors = sliderColors()
                )

                Text(
                    text = stringResource(R.string.resume_limit_label, draftResumeLimit),
                    style = TemplateTheme.TechMonoStyle.copy(color = TemplateTheme.SecondaryText)
                )
                val maxResume = (draftStopLimit - 1).coerceAtLeast(25).toFloat()
                Slider(
                    value = draftResumeLimit.toFloat().coerceAtMost(maxResume),
                    onValueChange = { v ->
                        draftResumeLimit = v.roundToInt()
                    },
                    onValueChangeFinished = {
                        onChangeLimits(draftStopLimit, draftResumeLimit)
                    },
                    valueRange = 20f..maxResume,
                    enabled = settings.chargeLimiterEnabled && allowChargeLimitEdit,
                    colors = sliderColors()
                )
                if (!allowChargeLimitEdit) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.hint_unplug_to_edit_limit),
                        style = TemplateTheme.CardSubtitleStyle.copy(
                            color = TemplateTheme.SecondaryText,
                            fontSize = 11.sp
                        )
                    )
                }
            }
        }

        // Bypass Charging Card
        item {
            SoftCard {
                SectionHeader(title = stringResource(R.string.section_bypass))
                Spacer(modifier = Modifier.height(10.dp))

                // Manual Bypass
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.bypass_manual_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(R.string.bypass_manual_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.manualBypassEnabled,
                        onCheckedChange = onToggleManualBypass,
                        colors = switchColors()
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = TemplateTheme.DividerColor
                )

                // Game Bypass
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.bypass_game_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(R.string.bypass_game_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.gameBypassEnabled,
                        onCheckedChange = onToggleGameBypass,
                        colors = switchColors()
                    )
                }

                if (settings.gameBypassEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(
                                R.string.tracker_active_label,
                                stringResource(trackerBackend.labelRes)
                            ),
                            style = TemplateTheme.TechMonoStyle.copy(
                                color = TemplateTheme.SecondaryText
                            )
                        )
                        OutlinedButton(onClick = onToggleTracker) {
                            Text(
                                text = stringResource(
                                    if (trackerRunning) R.string.btn_stop_tracker else R.string.btn_start_tracker
                                ),
                                fontSize = 12.sp
                            )
                        }
                    }
                    if (!foregroundPackage.isNullOrBlank()) {
                        Text(
                            text = foregroundPackage,
                            style = TemplateTheme.TechMonoStyle.copy(
                                fontSize = 11.sp,
                                color = TemplateTheme.TertiaryText
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = gamePkgInput,
                        onValueChange = { gamePkgInput = it },
                        placeholder = { Text(stringResource(R.string.game_package_hint), fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (gamePkgInput.isNotBlank()) {
                                onAddGamePackage(gamePkgInput)
                                gamePkgInput = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = TemplateTheme.Accent)
                    ) {
                        Text(stringResource(R.string.btn_add), fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                if (settings.gamePackages.isEmpty()) {
                    Text(
                        text = stringResource(R.string.game_packages_empty),
                        style = TemplateTheme.CardSubtitleStyle
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        settings.gamePackages.sorted().forEach { pkg ->
                            InputChip(
                                selected = pkg == foregroundPackage,
                                onClick = { onRemoveGamePackage(pkg) },
                                label = { Text(pkg, fontSize = 11.sp) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            )
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = TemplateTheme.DividerColor
                )

                // Thermal Bypass
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.bypass_thermal_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(R.string.bypass_thermal_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.thermalBypassEnabled,
                        onCheckedChange = onToggleThermalBypass,
                        colors = switchColors()
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.thermal_threshold_label, draftThermalThreshold),
                    style = TemplateTheme.TechMonoStyle.copy(color = TemplateTheme.PrimaryText)
                )
                Slider(
                    value = draftThermalThreshold,
                    onValueChange = { draftThermalThreshold = (it * 2f).roundToInt() / 2f },
                    onValueChangeFinished = { onChangeThermalThreshold(draftThermalThreshold) },
                    valueRange = 34f..50f,
                    enabled = settings.thermalBypassEnabled,
                    colors = sliderColors()
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = TemplateTheme.DividerColor
                )

                // Low-Battery Safety Floor (for Bypass)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.bypass_low_bat_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(R.string.bypass_low_bat_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.bypassLowBatteryFloorEnabled,
                        onCheckedChange = onToggleBypassLowBatteryFloor,
                        colors = switchColors()
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.bypass_low_bat_label, draftLowBatFloor),
                    style = TemplateTheme.TechMonoStyle.copy(color = TemplateTheme.PrimaryText)
                )
                Slider(
                    value = draftLowBatFloor.toFloat(),
                    onValueChange = { draftLowBatFloor = it.roundToInt() },
                    onValueChangeFinished = { onChangeBypassLowBatteryFloor(draftLowBatFloor) },
                    valueRange = 10f..35f,
                    enabled = settings.bypassLowBatteryFloorEnabled,
                    colors = sliderColors()
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = TemplateTheme.DividerColor
                )

                // Adaptive Power Source Profiles (AC / USB / Wireless)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.adaptive_source_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(R.string.adaptive_source_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.adaptiveSourceProfilesEnabled,
                        onCheckedChange = onToggleAdaptiveSourceProfiles,
                        colors = switchColors()
                    )
                }
            }
        }

        // Current Limiter Card
        item {
            val allowCurrentEdit = !telemetry.isPluggedIn
            val maxSliderMa = (detectedMaxCurrentMa ?: 5000).coerceIn(500, 12000)
            val displayCurrentMa = draftMaxCurrentMa.coerceIn(300, maxSliderMa)
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.section_current_limiter),
                            style = TemplateTheme.SectionTitleStyle
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.current_limiter_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.currentLimiterEnabled,
                        onCheckedChange = onToggleCurrentLimiter,
                        enabled = allowCurrentEdit,
                        colors = switchColors()
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.max_current_label, displayCurrentMa),
                    style = TemplateTheme.TechMonoStyle.copy(color = TemplateTheme.PrimaryText)
                )
                Slider(
                    value = displayCurrentMa.toFloat(),
                    onValueChange = { v ->
                        draftMaxCurrentMa = ((v / 100f).roundToInt() * 100).coerceIn(300, maxSliderMa)
                    },
                    onValueChangeFinished = { onChangeMaxCurrent(draftMaxCurrentMa.coerceIn(300, maxSliderMa)) },
                    valueRange = 300f..maxSliderMa.toFloat(),
                    enabled = settings.currentLimiterEnabled && allowCurrentEdit,
                    colors = sliderColors()
                )
                if (detectedMaxCurrentMa != null) {
                    Text(
                        text = stringResource(R.string.detected_max_current_label, detectedMaxCurrentMa),
                        style = TemplateTheme.TechMonoStyle.copy(
                            color = TemplateTheme.TertiaryText,
                            fontSize = 11.sp
                        )
                    )
                }
                if (!allowCurrentEdit) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.hint_unplug_to_edit_limit),
                        style = TemplateTheme.CardSubtitleStyle.copy(
                            color = TemplateTheme.SecondaryText,
                            fontSize = 11.sp
                        )
                    )
                }
                if (settings.currentLimiterEnabled && !canLimitCurrent) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.warning_current_limit_unavailable),
                        style = TemplateTheme.CardSubtitleStyle.copy(
                            color = TemplateTheme.StatusAmber,
                            fontSize = 12.sp
                        )
                    )
                }
            }
        }

        // Voltage Limiter Card
        item {
            val allowVoltageEdit = !telemetry.isPluggedIn
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.section_voltage_limiter),
                            style = TemplateTheme.SectionTitleStyle
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.voltage_limiter_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.voltageLimiterEnabled,
                        onCheckedChange = onToggleVoltageLimiter,
                        enabled = allowVoltageEdit,
                        colors = switchColors()
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.max_voltage_label, draftMaxVoltageMv),
                    style = TemplateTheme.TechMonoStyle.copy(color = TemplateTheme.PrimaryText)
                )
                Slider(
                    value = draftMaxVoltageMv.toFloat(),
                    onValueChange = { v ->
                        draftMaxVoltageMv = ((v / 25f).roundToInt() * 25).coerceIn(3900, 4450)
                    },
                    onValueChangeFinished = { onChangeMaxVoltage(draftMaxVoltageMv) },
                    valueRange = 3900f..4450f,
                    enabled = settings.voltageLimiterEnabled && allowVoltageEdit,
                    colors = sliderColors()
                )
                if (!allowVoltageEdit) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.hint_unplug_to_edit_limit),
                        style = TemplateTheme.CardSubtitleStyle.copy(
                            color = TemplateTheme.SecondaryText,
                            fontSize = 11.sp
                        )
                    )
                }
                if (settings.voltageLimiterEnabled && !canLimitVoltage) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.warning_voltage_limit_unavailable),
                        style = TemplateTheme.CardSubtitleStyle.copy(
                            color = TemplateTheme.StatusAmber,
                            fontSize = 12.sp
                        )
                    )
                }
            }
        }

        // Safety Watchdog Emergency Reset Card
        item {
            SoftCard {
                SectionHeader(title = stringResource(R.string.section_watchdog))
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.watchdog_desc),
                    style = TemplateTheme.CardSubtitleStyle
                )
                Spacer(modifier = Modifier.height(8.dp))
                val lastResetText = if (lastWatchdogResetMs > 0L) {
                    SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(Date(lastWatchdogResetMs))
                } else {
                    stringResource(R.string.watchdog_never)
                }
                Text(
                    text = stringResource(R.string.watchdog_last_reset, lastResetText),
                    style = TemplateTheme.TechMonoStyle.copy(
                        fontSize = 11.sp,
                        color = TemplateTheme.TertiaryText
                    )
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onEmergencyReset,
                    colors = ButtonDefaults.buttonColors(containerColor = TemplateTheme.Accent),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = AppIcons.WarningAmber,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.btn_emergency_reset))
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(TemplateTheme.ElevatedSurface)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Column {
            Text(
                text = label,
                fontSize = 11.sp,
                color = TemplateTheme.SecondaryText
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = TemplateTheme.TechMonoStyle.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TemplateTheme.PrimaryText
                )
            )
        }
    }
}

@Composable
internal fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = TemplateTheme.Accent,
    uncheckedThumbColor = TemplateTheme.SecondaryText,
    uncheckedTrackColor = TemplateTheme.PillBackground
)

@Composable
internal fun sliderColors() = SliderDefaults.colors(
    thumbColor = TemplateTheme.Accent,
    activeTrackColor = TemplateTheme.Accent,
    inactiveTrackColor = TemplateTheme.PillBackground
)
