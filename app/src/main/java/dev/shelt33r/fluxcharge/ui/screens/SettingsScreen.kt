package dev.shelt33r.fluxcharge.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shelt33r.fluxcharge.R
import dev.shelt33r.fluxcharge.data.AppLanguage
import dev.shelt33r.fluxcharge.data.FluxChargeSettings
import dev.shelt33r.fluxcharge.data.TemplateFontOption
import dev.shelt33r.fluxcharge.domain.DetectedNodes
import dev.shelt33r.fluxcharge.domain.NodeCapability
import dev.shelt33r.fluxcharge.system.PrivilegeState
import dev.shelt33r.fluxcharge.ui.components.CapsuleBadge
import dev.shelt33r.fluxcharge.ui.components.SectionHeader
import dev.shelt33r.fluxcharge.ui.components.SoftCard
import dev.shelt33r.fluxcharge.ui.theme.TemplateTheme
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: FluxChargeSettings,
    privilegeState: PrivilegeState,
    detectedNodes: DetectedNodes,
    isScanningNodes: Boolean,
    isVerifyingNode: Boolean,
    shellOutput: String,
    lastControlLog: String,
    backupStatus: String?,
    onRefreshPrivileges: () -> Unit,
    onRequestShizuku: () -> Unit,
    onConnectAdb: (Int) -> Unit,
    onDisconnectAdb: () -> Unit,
    onRunShellId: () -> Unit,
    onScanNodes: () -> Unit,
    onVerifyNode: () -> Unit,
    onSelectSwitchPath: (String?) -> Unit,
    onEmergencyReset: () -> Unit,
    onToggleAlarmSync: (Boolean) -> Unit,
    onChangeAlarmLead: (Int) -> Unit,
    onChangeAlarmHold: (Int) -> Unit,
    onTogglePolicyNotification: (Boolean) -> Unit,
    onToggleStartOnBoot: (Boolean) -> Unit,
    batteryOptimizationIgnored: Boolean,
    onRequestUnrestrictedBattery: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectFont: (TemplateFontOption) -> Unit,
    onToggleOled: (Boolean) -> Unit,
    onToggleBackdrop: (Boolean) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    contentPadding: PaddingValues
) {
    var adbPortText by rememberSaveable { mutableStateOf(privilegeState.adbPort.toString()) }
    var draftAlarmLead by remember { mutableIntStateOf(settings.alarmTopUpLeadMinutes) }
    var draftAlarmHold by remember { mutableIntStateOf(settings.alarmHoldPercent) }

    LaunchedEffect(settings.alarmTopUpLeadMinutes) { draftAlarmLead = settings.alarmTopUpLeadMinutes }
    LaunchedEffect(settings.alarmHoldPercent) { draftAlarmHold = settings.alarmHoldPercent }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Privileges & Shell
        item {
            SoftCard {
                SectionHeader(title = stringResource(R.string.section_privileges))
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(privilegeState.statusDetailRes),
                    style = TemplateTheme.CardSubtitleStyle
                )
                if (!privilegeState.rootGranted) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.privilege_root_restart_hint),
                        style = TemplateTheme.CardSubtitleStyle.copy(
                            color = TemplateTheme.StatusAmber,
                            fontSize = 11.sp
                        )
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRefreshPrivileges,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.btn_refresh), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onRequestShizuku,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.btn_request_shizuku), fontSize = 12.sp)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = adbPortText,
                        onValueChange = { adbPortText = it.filter(Char::isDigit).take(5) },
                        label = { Text(stringResource(R.string.adb_port_label), fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (privilegeState.adbConnected) {
                        OutlinedButton(onClick = onDisconnectAdb) {
                            Text(stringResource(R.string.btn_disconnect_adb), fontSize = 12.sp)
                        }
                    } else {
                        Button(
                            onClick = {
                                val port = adbPortText.toIntOrNull() ?: privilegeState.adbPort
                                onConnectAdb(port)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TemplateTheme.Accent)
                        ) {
                            Text(stringResource(R.string.btn_connect_adb), fontSize = 12.sp)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onRunShellId,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.btn_run_id), fontSize = 12.sp)
                }
                if (shellOutput.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = shellOutput,
                        style = TemplateTheme.TechMonoStyle.copy(
                            fontSize = 11.sp,
                            color = TemplateTheme.SecondaryText
                        )
                    )
                }
            }
        }

        // Kernel Nodes & Watchdog
        item {
            SoftCard {
                SectionHeader(
                    title = stringResource(R.string.section_kernel_nodes),
                    trailing = {
                        OutlinedButton(onClick = onScanNodes, enabled = !isScanningNodes) {
                            Text(
                                text = stringResource(
                                    if (isScanningNodes) R.string.nodes_scanning else R.string.btn_scan_nodes
                                ),
                                fontSize = 11.sp
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.nodes_summary,
                        detectedNodes.allNodes.size,
                        detectedNodes.writableControlNodes.size
                    ),
                    style = TemplateTheme.CardSubtitleStyle
                )
                if (detectedNodes.writableControlNodes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onVerifyNode,
                        enabled = !isVerifyingNode && !isScanningNodes,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isVerifyingNode) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = TemplateTheme.Accent
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = stringResource(
                                if (isVerifyingNode) R.string.nodes_verifying else R.string.btn_verify_node
                            ),
                            fontSize = 12.sp
                        )
                    }
                    if (isVerifyingNode) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = TemplateTheme.Accent,
                            trackColor = TemplateTheme.PillBackground
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (detectedNodes.allNodes.isEmpty()) {
                    Text(
                        text = stringResource(R.string.nodes_empty),
                        style = TemplateTheme.CardSubtitleStyle
                    )
                } else {
                    detectedNodes.allNodes.forEach { node ->
                        val isSelectableSwitch = node.writable && (
                            node.capability == NodeCapability.INPUT_SUSPEND ||
                                node.capability == NodeCapability.CHARGE_SWITCH ||
                                node.capability == NodeCapability.CHARGE_CONTROL_LIMIT
                            )
                        val isSelected = settings.selectedSwitchPath == node.path
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isSelectableSwitch) {
                                        Modifier.clickable(enabled = !isVerifyingNode && !isScanningNodes) {
                                            onSelectSwitchPath(if (isSelected) null else node.path)
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isSelected) "● ${node.name}" else node.name,
                                    style = TemplateTheme.TechMonoStyle.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSelected) TemplateTheme.StatusGreen else TemplateTheme.PrimaryText
                                    )
                                )
                                Text(
                                    text = node.path,
                                    style = TemplateTheme.TechMonoStyle.copy(
                                        fontSize = 10.sp,
                                        color = TemplateTheme.TertiaryText
                                    )
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            if (node.capability != NodeCapability.BATTERY_HEALTH) {
                                CapsuleBadge(
                                    text = stringResource(
                                        when {
                                            isSelected -> R.string.node_selected
                                            node.writable -> R.string.node_rw
                                            else -> R.string.node_ro
                                        }
                                    ),
                                    dotColor = if (node.writable) TemplateTheme.StatusGreen else TemplateTheme.SecondaryText
                                )
                            }
                        }
                        HorizontalDivider(color = TemplateTheme.DividerColor)
                    }
                }
                if (lastControlLog.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = lastControlLog,
                        style = TemplateTheme.TechMonoStyle.copy(
                            fontSize = 11.sp,
                            color = if (isVerifyingNode) TemplateTheme.StatusAmber else TemplateTheme.TertiaryText
                        )
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onEmergencyReset,
                    colors = ButtonDefaults.buttonColors(containerColor = TemplateTheme.Accent),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.btn_emergency_reset))
                }
            }
        }

        // Smart Alarm Sync settings
        item {
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.alarm_enable_title),
                            style = TemplateTheme.SectionTitleStyle
                        )
                        Text(
                            text = stringResource(
                                R.string.alarm_sync_desc,
                                settings.alarmHoldPercent,
                                settings.alarmTopUpLeadMinutes
                            ),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.smartAlarmSyncEnabled,
                        onCheckedChange = onToggleAlarmSync,
                        colors = switchColors()
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.alarm_lead_label, draftAlarmLead),
                    style = TemplateTheme.TechMonoStyle.copy(color = TemplateTheme.PrimaryText)
                )
                Slider(
                    value = draftAlarmLead.toFloat(),
                    onValueChange = { draftAlarmLead = it.roundToInt() },
                    onValueChangeFinished = { onChangeAlarmLead(draftAlarmLead) },
                    valueRange = 10f..60f,
                    enabled = settings.smartAlarmSyncEnabled,
                    colors = sliderColors()
                )
                Text(
                    text = stringResource(R.string.alarm_hold_label, draftAlarmHold),
                    style = TemplateTheme.TechMonoStyle.copy(color = TemplateTheme.SecondaryText)
                )
                Slider(
                    value = draftAlarmHold.toFloat(),
                    onValueChange = { draftAlarmHold = it.roundToInt() },
                    onValueChangeFinished = { onChangeAlarmHold(draftAlarmHold) },
                    valueRange = 50f..95f,
                    enabled = settings.smartAlarmSyncEnabled,
                    colors = sliderColors()
                )
            }
        }

        // Start on boot / Autostart
        item {
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.start_on_boot_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(R.string.start_on_boot_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.startOnBootEnabled,
                        onCheckedChange = onToggleStartOnBoot,
                        colors = switchColors()
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = TemplateTheme.SecondaryText.copy(alpha = 0.16f))
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.battery_unrestricted_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(
                                if (batteryOptimizationIgnored) {
                                    R.string.battery_unrestricted_granted
                                } else {
                                    R.string.battery_unrestricted_desc
                                }
                            ),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    if (!batteryOptimizationIgnored) {
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(onClick = onRequestUnrestrictedBattery) {
                            Text(text = stringResource(R.string.battery_unrestricted_btn))
                        }
                    }
                }
            }
        }

        // Policy Status Notification
        item {
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.policy_notif_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(R.string.policy_notif_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.policyNotificationEnabled,
                        onCheckedChange = onTogglePolicyNotification,
                        colors = switchColors()
                    )
                }
            }
        }

        // Language
        item {
            SoftCard {
                SectionHeader(title = stringResource(R.string.section_language))
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.language_desc),
                    style = TemplateTheme.CardSubtitleStyle
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.language == lang,
                            onClick = { onSelectLanguage(lang) },
                            label = { Text(lang.displayName) }
                        )
                    }
                }
            }
        }

        // Typography
        item {
            SoftCard {
                SectionHeader(title = stringResource(R.string.section_typography))
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TemplateFontOption.entries.forEach { option ->
                        FilterChip(
                            selected = settings.fontOption == option,
                            onClick = { onSelectFont(option) },
                            label = { Text(option.title, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // Appearance
        item {
            SoftCard {
                SectionHeader(title = stringResource(R.string.section_appearance))
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.setting_oled_mode),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(R.string.setting_oled_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Switch(
                        checked = settings.oledModeEnabled,
                        onCheckedChange = onToggleOled,
                        colors = switchColors()
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = TemplateTheme.DividerColor
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.setting_backdrop),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TemplateTheme.PrimaryText
                        )
                        Text(
                            text = stringResource(R.string.setting_backdrop_desc),
                            style = TemplateTheme.CardSubtitleStyle
                        )
                    }
                    Switch(
                        checked = settings.staticBackdropEnabled,
                        onCheckedChange = onToggleBackdrop,
                        colors = switchColors()
                    )
                }
            }
        }

        // Backup & Restore
        item {
            SoftCard {
                SectionHeader(title = stringResource(R.string.section_backup))
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportJson,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.btn_export_json), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onImportJson,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.btn_import_json), fontSize = 12.sp)
                    }
                }
                if (!backupStatus.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = backupStatus,
                        style = TemplateTheme.TechMonoStyle.copy(
                            fontSize = 11.sp,
                            color = TemplateTheme.StatusGreen
                        )
                    )
                }
            }
        }
    }
}
