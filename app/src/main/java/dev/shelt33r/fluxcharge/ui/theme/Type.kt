@file:OptIn(ExperimentalTextApi::class)

package dev.shelt33r.fluxcharge.ui.theme

import android.content.Context
import android.graphics.Typeface as AndroidTypeface
import android.graphics.fonts.Font as NativeFont
import android.graphics.fonts.FontFamily as NativeFontFamily
import android.graphics.fonts.FontStyle as NativeFontStyle
import android.os.Build
import androidx.annotation.FontRes
import androidx.annotation.RequiresApi
import androidx.compose.material3.Typography
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.shelt33r.fluxcharge.R
import dev.shelt33r.fluxcharge.data.TemplateFontOption
import java.util.concurrent.ConcurrentHashMap

private fun variableFontFamily(@FontRes resId: Int): FontFamily = FontFamily(
    Font(
        resId = resId,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400))
    ),
    Font(
        resId = resId,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500))
    ),
    Font(
        resId = resId,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600))
    ),
    Font(
        resId = resId,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))
    ),
    Font(
        resId = resId,
        weight = FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(800))
    )
)

val OnestFontFamily: FontFamily = variableFontFamily(R.font.onest_variable)
val NunitoFontFamily: FontFamily = variableFontFamily(R.font.nunito_variable)
val GoogleSansFlexFontFamily: FontFamily = FontFamily(
    Font(resId = R.font.google_sans_flex_regular, weight = FontWeight.Normal),
    Font(resId = R.font.google_sans_flex_medium, weight = FontWeight.Medium),
    Font(resId = R.font.google_sans_flex_semibold, weight = FontWeight.SemiBold),
    Font(resId = R.font.google_sans_flex_bold, weight = FontWeight.Bold),
    Font(resId = R.font.google_sans_flex_extrabold, weight = FontWeight.ExtraBold)
)
val InterFontFamily: FontFamily = FontFamily(
    Font(resId = R.font.inter_regular, weight = FontWeight.Normal),
    Font(resId = R.font.inter_medium, weight = FontWeight.Medium),
    Font(resId = R.font.inter_semibold, weight = FontWeight.SemiBold),
    Font(resId = R.font.inter_bold, weight = FontWeight.Bold),
    Font(resId = R.font.inter_extrabold, weight = FontWeight.ExtraBold)
)

/**
 * Composite font family: Quicksand for Latin & digits, falling back to Nunito for Cyrillic on API 29+.
 */
val NunitoQuicksandFontFamily: FontFamily = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    FontFamily(
        CompositeQuicksandNunitoFont(R.font.quicksand_regular, FontWeight.Normal, 400),
        CompositeQuicksandNunitoFont(R.font.quicksand_regular, FontWeight.Medium, 400),
        CompositeQuicksandNunitoFont(R.font.quicksand_bold, FontWeight.SemiBold, 700),
        CompositeQuicksandNunitoFont(R.font.quicksand_bold, FontWeight.Bold, 700),
        CompositeQuicksandNunitoFont(R.font.quicksand_bold, FontWeight.ExtraBold, 700)
    )
} else {
    FontFamily(
        Font(R.font.quicksand_regular, FontWeight.Normal),
        Font(R.font.quicksand_regular, FontWeight.Medium),
        Font(R.font.quicksand_bold, FontWeight.SemiBold),
        Font(R.font.quicksand_bold, FontWeight.Bold)
    )
}

@RequiresApi(Build.VERSION_CODES.Q)
private class CompositeQuicksandNunitoFont(
    @FontRes val quicksandResId: Int,
    override val weight: FontWeight,
    val nunitoWeight: Int
) : AndroidFont(
    loadingStrategy = FontLoadingStrategy.Blocking,
    typefaceLoader = CompositeTypefaceLoader,
    variationSettings = FontVariation.Settings()
) {
    override val style: FontStyle = FontStyle.Normal

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CompositeQuicksandNunitoFont) return false
        return quicksandResId == other.quicksandResId &&
            weight == other.weight &&
            nunitoWeight == other.nunitoWeight
    }

    override fun hashCode(): Int {
        var result = quicksandResId
        result = 31 * result + weight.hashCode()
        result = 31 * result + nunitoWeight
        return result
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
private object CompositeTypefaceLoader : AndroidFont.TypefaceLoader {

    private val cache = ConcurrentHashMap<String, AndroidTypeface>()

    override fun loadBlocking(context: Context, font: AndroidFont): AndroidTypeface? {
        val f = font as? CompositeQuicksandNunitoFont ?: return null
        val key = "${f.quicksandResId}_${f.weight.weight}_${f.nunitoWeight}"
        cache[key]?.let { return it }

        return try {
            val res = context.resources
            val primaryFont = NativeFont.Builder(res, f.quicksandResId)
                .setWeight(f.weight.weight)
                .setSlant(NativeFontStyle.FONT_SLANT_UPRIGHT)
                .build()
            val primaryFamily = NativeFontFamily.Builder(primaryFont).build()

            val fallbackFont = NativeFont.Builder(res, R.font.nunito_variable)
                .setFontVariationSettings("'wght' ${f.nunitoWeight}")
                .setWeight(f.weight.weight)
                .setSlant(NativeFontStyle.FONT_SLANT_UPRIGHT)
                .build()
            val fallbackFamily = NativeFontFamily.Builder(fallbackFont).build()

            val typeface = AndroidTypeface.CustomFallbackBuilder(primaryFamily)
                .addCustomFallback(fallbackFamily)
                .setStyle(NativeFontStyle(f.weight.weight, NativeFontStyle.FONT_SLANT_UPRIGHT))
                .build()
            cache.putIfAbsent(key, typeface) ?: typeface
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): AndroidTypeface? =
        loadBlocking(context, font)
}

fun TemplateFontOption.toFontFamily(): FontFamily = when (this) {
    TemplateFontOption.ONEST -> OnestFontFamily
    TemplateFontOption.NUNITO -> NunitoFontFamily
    TemplateFontOption.NUNITO_QUICKSAND -> NunitoQuicksandFontFamily
    TemplateFontOption.GOOGLE_SANS_FLEX -> GoogleSansFlexFontFamily
    TemplateFontOption.INTER -> InterFontFamily
    TemplateFontOption.SYSTEM -> FontFamily.Default
}

val LocalTemplateFontFamily = staticCompositionLocalOf<FontFamily> { NunitoQuicksandFontFamily }

@Suppress("DEPRECATION")
val TemplatePlatformStyle = PlatformTextStyle(includeFontPadding = false)

fun createTemplateTypography(fontFamily: FontFamily): Typography {
    return Typography(
        displaySmall = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.Bold,
            fontSize = 32.sp,
            lineHeight = 38.sp
        ),
        headlineMedium = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            lineHeight = 32.sp
        ),
        headlineSmall = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp,
            lineHeight = 28.sp
        ),
        titleLarge = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 26.sp
        ),
        titleMedium = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 22.sp
        ),
        titleSmall = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 22.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 19.sp
        ),
        bodySmall = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 16.sp
        ),
        labelLarge = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 18.sp
        ),
        labelMedium = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontFeatureSettings = "tnum"
        ),
        labelSmall = TextStyle(
            fontFamily = fontFamily,
            platformStyle = TemplatePlatformStyle,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontFeatureSettings = "tnum"
        )
    )
}
