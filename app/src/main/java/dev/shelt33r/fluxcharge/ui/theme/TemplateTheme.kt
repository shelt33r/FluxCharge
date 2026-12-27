package dev.shelt33r.fluxcharge.ui.theme

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shelt33r.fluxcharge.data.AppLanguage
import dev.shelt33r.fluxcharge.data.TemplateFontOption

val LocalOledMode = staticCompositionLocalOf { false }
val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.RU }

object TemplateTheme {
    val Accent = Color(0xFFE91E5A)
    val AccentContainer = Color(0x28E91E5A)
    val StatusGreen = Color(0xFF34D399)
    val StatusAmber = Color(0xFFFBBF24)
    val OledBorderColor = Color.White.copy(alpha = 0.08f)

    val Background: Color
        @Composable
        get() = if (LocalOledMode.current) Color.Black else Color(0xFF0D0D0F)

    val CardSurface: Color
        @Composable
        get() = if (LocalOledMode.current) Color.Black else Color(0xFF1C1C20)

    val SettingsCardSurface: Color
        @Composable
        get() = if (LocalOledMode.current) Color.Black else Color(0xFF1E1E22)

    val ElevatedSurface: Color
        @Composable
        get() = if (LocalOledMode.current) Color(0xFF121214) else Color(0xFF242429)

    val NavPillBackground: Color
        @Composable
        get() = if (LocalOledMode.current) Color(0xFF0B0B0D) else Color(0xE616161A)

    val PillBackground = Color.White.copy(alpha = 0.10f)
    val PrimaryText = Color.White
    val SecondaryText = Color.White.copy(alpha = 0.65f)
    val TertiaryText = Color.White.copy(alpha = 0.45f)
    val DividerColor = Color.White.copy(alpha = 0.08f)

    val SectionTitleStyle: TextStyle
        @Composable
        get() = TextStyle(
            fontFamily = LocalTemplateFontFamily.current,
            platformStyle = TemplatePlatformStyle,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )

    val CardSubtitleStyle: TextStyle
        @Composable
        get() = TextStyle(
            fontFamily = LocalTemplateFontFamily.current,
            platformStyle = TemplatePlatformStyle,
            fontSize = 13.sp,
            fontWeight = FontWeight.Normal,
            color = SecondaryText
        )

    /**
     * Tabular monospace numeric style (`tnum`) for stable counters, Hz badges, hashes, and metrics.
     */
    val TechMonoStyle: TextStyle
        @Composable
        get() = TextStyle(
            fontFamily = LocalTemplateFontFamily.current,
            platformStyle = TemplatePlatformStyle,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum"
        )
}

@Composable
fun Modifier.oledCardBorder(cornerRadius: Dp = 20.dp): Modifier =
    if (LocalOledMode.current) {
        this.border(0.75.dp, TemplateTheme.OledBorderColor, RoundedCornerShape(cornerRadius))
    } else {
        this
    }

@Composable
fun TemplateAppTheme(
    fontOption: TemplateFontOption = TemplateFontOption.NUNITO_QUICKSAND,
    language: AppLanguage = AppLanguage.systemDefault(),
    oledMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val fontFamily = remember(fontOption) { fontOption.toFontFamily() }
    val typography = remember(fontFamily) { createTemplateTypography(fontFamily) }
    val baseStyle = remember(fontFamily, fontOption) {
        TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            letterSpacing = if (fontOption == TemplateFontOption.INTER) (-0.25).sp else 0.sp
        )
    }

    val colors = darkColorScheme(
        primary = TemplateTheme.Accent,
        background = if (oledMode) Color.Black else Color(0xFF0D0D0F),
        surface = if (oledMode) Color.Black else Color(0xFF1C1C20),
        onPrimary = Color.White,
        onBackground = Color.White,
        onSurface = Color.White
    )

    CompositionLocalProvider(
        LocalTemplateFontFamily provides fontFamily,
        LocalAppLanguage provides language,
        LocalOledMode provides oledMode
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = typography
        ) {
            CompositionLocalProvider(
                LocalTextStyle provides LocalTextStyle.current.merge(baseStyle)
            ) {
                content()
            }
        }
    }
}
