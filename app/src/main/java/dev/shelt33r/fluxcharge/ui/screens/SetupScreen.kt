package dev.shelt33r.fluxcharge.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shelt33r.fluxcharge.R
import dev.shelt33r.fluxcharge.domain.DetectedNodes
import dev.shelt33r.fluxcharge.system.PrivilegeMode
import dev.shelt33r.fluxcharge.system.PrivilegeState
import dev.shelt33r.fluxcharge.ui.components.CapsuleBadge
import dev.shelt33r.fluxcharge.ui.components.SoftCard
import dev.shelt33r.fluxcharge.ui.theme.TemplateTheme

@Composable
fun SetupScreen(
    privilegeState: PrivilegeState,
    detectedNodes: DetectedNodes,
    onRequestRoot: () -> Unit,
    onRequestShizuku: () -> Unit,
    onConnectAdb: (Int) -> Unit,
    onContinue: () -> Unit
) {
    var adbPortText by rememberSaveable { mutableStateOf(privilegeState.adbPort.toString()) }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val modeBadgeLabelRes = when (privilegeState.mode) {
        PrivilegeMode.ROOT -> R.string.priv_root
        PrivilegeMode.SHIZUKU -> R.string.priv_shizuku
        PrivilegeMode.ADB_LOCAL -> R.string.priv_adb
        PrivilegeMode.STANDARD -> R.string.priv_standard
    }
    val modeBadgeColor = when (privilegeState.mode) {
        PrivilegeMode.ROOT -> TemplateTheme.StatusGreen
        PrivilegeMode.SHIZUKU, PrivilegeMode.ADB_LOCAL -> TemplateTheme.StatusAmber
        PrivilegeMode.STANDARD -> TemplateTheme.SecondaryText
    }
    val hasPrivilege = privilegeState.mode != PrivilegeMode.STANDARD

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = statusBarTop + 20.dp,
            bottom = navBarBottom + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.setup_title),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = TemplateTheme.PrimaryText
                    )
                    CapsuleBadge(
                        text = stringResource(modeBadgeLabelRes),
                        dotColor = modeBadgeColor,
                        contentColor = TemplateTheme.PrimaryText
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.setup_subtitle),
                    style = TemplateTheme.CardSubtitleStyle
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(privilegeState.statusDetailRes),
                    style = TemplateTheme.TechMonoStyle.copy(
                        fontSize = 12.sp,
                        color = if (hasPrivilege) TemplateTheme.StatusGreen else TemplateTheme.SecondaryText
                    )
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        R.string.setup_status_nodes,
                        detectedNodes.allNodes.size,
                        detectedNodes.writableControlNodes.size
                    ),
                    style = TemplateTheme.TechMonoStyle.copy(
                        fontSize = 11.sp,
                        color = TemplateTheme.TertiaryText
                    )
                )
            }
        }

        // Root card
        item {
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.setup_root_title),
                        style = TemplateTheme.SectionTitleStyle
                    )
                    CapsuleBadge(
                        text = stringResource(
                            if (privilegeState.rootGranted) R.string.setup_badge_active
                            else R.string.setup_badge_recommended
                        ),
                        dotColor = if (privilegeState.rootGranted) TemplateTheme.StatusGreen else TemplateTheme.Accent,
                        contentColor = TemplateTheme.PrimaryText
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.setup_root_desc),
                    style = TemplateTheme.CardSubtitleStyle
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onRequestRoot,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = TemplateTheme.Accent)
                ) {
                    Text(stringResource(R.string.setup_btn_root))
                }
            }
        }

        // Shizuku card
        item {
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.setup_shizuku_title),
                        style = TemplateTheme.SectionTitleStyle
                    )
                    if (privilegeState.shizukuPermissionGranted) {
                        CapsuleBadge(
                            text = stringResource(R.string.setup_badge_active),
                            dotColor = TemplateTheme.StatusGreen,
                            contentColor = TemplateTheme.PrimaryText
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.setup_shizuku_desc),
                    style = TemplateTheme.CardSubtitleStyle
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onRequestShizuku,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.btn_request_shizuku))
                }
            }
        }

        // Local ADB card
        item {
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.setup_adb_title),
                        style = TemplateTheme.SectionTitleStyle
                    )
                    if (privilegeState.adbConnected) {
                        CapsuleBadge(
                            text = stringResource(R.string.setup_badge_active),
                            dotColor = TemplateTheme.StatusGreen,
                            contentColor = TemplateTheme.PrimaryText
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.setup_adb_desc),
                    style = TemplateTheme.CardSubtitleStyle
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = adbPortText,
                        onValueChange = { adbPortText = it.filter(Char::isDigit).take(5) },
                        label = { Text(stringResource(R.string.adb_port_label), fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            val port = adbPortText.toIntOrNull()?.coerceIn(1, 65535) ?: privilegeState.adbPort
                            onConnectAdb(port)
                        }
                    ) {
                        Text(stringResource(R.string.btn_connect_adb), fontSize = 12.sp)
                    }
                }
            }
        }

        // Actions
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onContinue,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (hasPrivilege) TemplateTheme.Accent else TemplateTheme.CardSurface
                )
            ) {
                Text(
                    text = stringResource(R.string.setup_btn_continue),
                    color = TemplateTheme.PrimaryText
                )
            }
            if (!hasPrivilege) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(onClick = onContinue) {
                        Text(
                            text = stringResource(R.string.setup_btn_skip),
                            color = TemplateTheme.SecondaryText,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}
