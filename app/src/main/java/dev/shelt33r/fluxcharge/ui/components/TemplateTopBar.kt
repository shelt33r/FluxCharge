package dev.shelt33r.fluxcharge.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shelt33r.fluxcharge.R
import dev.shelt33r.fluxcharge.system.PrivilegeMode
import dev.shelt33r.fluxcharge.system.PrivilegeState
import dev.shelt33r.fluxcharge.ui.theme.TemplateTheme
import java.util.Locale

@Composable
fun TemplateTopBar(
    privilegeState: PrivilegeState,
    batteryPercent: Int,
    powerWatts: Float,
    bypassActive: Boolean,
    onPrivilegeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val (privLabel, dotColor, bgColor, borderColor, textColor) = when (privilegeState.mode) {
        PrivilegeMode.ROOT -> TopBadgeStyle(
            stringResource(R.string.priv_root),
            TemplateTheme.StatusGreen,
            TemplateTheme.PillBackground,
            TemplateTheme.DividerColor,
            TemplateTheme.PrimaryText
        )
        PrivilegeMode.SHIZUKU -> TopBadgeStyle(
            stringResource(R.string.priv_shizuku),
            TemplateTheme.StatusGreen,
            TemplateTheme.PillBackground,
            TemplateTheme.DividerColor,
            TemplateTheme.PrimaryText
        )
        PrivilegeMode.ADB_LOCAL -> TopBadgeStyle(
            stringResource(R.string.priv_adb),
            TemplateTheme.StatusAmber,
            TemplateTheme.PillBackground,
            TemplateTheme.DividerColor,
            TemplateTheme.PrimaryText
        )
        PrivilegeMode.STANDARD -> TopBadgeStyle(
            stringResource(R.string.priv_standard),
            TemplateTheme.Accent,
            TemplateTheme.AccentContainer,
            TemplateTheme.Accent.copy(alpha = 0.55f),
            TemplateTheme.PrimaryText
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (bypassActive) TemplateTheme.StatusAmber else TemplateTheme.StatusGreen)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "FLUXCHARGE",
                style = TemplateTheme.TechMonoStyle.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                    color = TemplateTheme.PrimaryText
                )
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val wattStr = String.format(Locale.US, "%.1f", powerWatts)
            CapsuleBadge(text = "$batteryPercent% • ${wattStr}W")
            CapsuleBadge(
                text = privLabel,
                dotColor = dotColor,
                backgroundColor = bgColor,
                borderColor = borderColor,
                contentColor = textColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPrivilegeClick()
                    }
            )
        }
    }
}

private data class TopBadgeStyle(
    val label: String,
    val dotColor: Color,
    val bgColor: Color,
    val borderColor: Color,
    val textColor: Color
)
