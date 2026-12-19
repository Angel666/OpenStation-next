package com.openstation.launcher.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Shapes
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import com.openstation.launcher.R

val YandexDisplayFontFamily = FontFamily(
    Font(R.font.ys_display_regular, FontWeight.Normal),
    Font(R.font.ys_display_medium, FontWeight.Medium),
    Font(R.font.ys_display_bold, FontWeight.Bold)
)

val YandexTextFontFamily = FontFamily(
    Font(R.font.ys_text_medium, FontWeight.Normal),
    Font(R.font.ys_display_medium, FontWeight.Medium),
    Font(R.font.ys_display_bold, FontWeight.Bold)
)

@Immutable
data class OpenStationPalette(
    val themeId: String = "obsidian_gold",
    val background: Color = Color(0xFF0B0D12),
    val surface1: Color = Color(0xFF141821),
    val surface2: Color = Color(0xFF1C222F),
    val surface3: Color = Color(0xFF252D3D),
    val border: Color = Color(0xFF2C3548),
    val focusBorder: Color = Color(0xFFF8FAFC),
    val accent: Color = Color(0xFF60A5FA),
    val secondaryAccent: Color = Color(0xFF38BDF8),
    val textPrimary: Color = Color(0xFFF8FAFC),
    val textSecondary: Color = Color(0xFFA8B3C7),
    val textMuted: Color = Color(0xFF6B778D),
    val success: Color = Color(0xFF34D399),
    val warning: Color = Color(0xFFFBBF24),
    val danger: Color = Color(0xFFF87171)
)

val LocalOpenStationPalette = staticCompositionLocalOf { OpenStationPalette() }

fun paletteForTheme(themeId: String): OpenStationPalette {
    val resolvedId = LiquidGlassKit.THEMES.firstOrNull { it.id == themeId }?.id ?: "obsidian_gold"
    return when (resolvedId) {
        "abyssal_cyan" -> OpenStationPalette(
            themeId = "abyssal_cyan",
            background = Color(0xFF070E17),
            surface1 = Color(0xFF0E1826),
            surface2 = Color(0xFF152336),
            surface3 = Color(0xFF1D2F47),
            border = Color(0xFF273E5C),
            focusBorder = Color(0xFFF0F9FF),
            accent = Color(0xFF22D3EE),
            secondaryAccent = Color(0xFF7DD3FC),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFFA7C0D8),
            textMuted = Color(0xFF6B85A0)
        )
        "nebula_violet" -> OpenStationPalette(
            themeId = "nebula_violet",
            background = Color(0xFF0C0917),
            surface1 = Color(0xFF151127),
            surface2 = Color(0xFF1F1938),
            surface3 = Color(0xFF2A224A),
            border = Color(0xFF372D5E),
            focusBorder = Color(0xFFF5F3FF),
            accent = Color(0xFFA78BFA),
            secondaryAccent = Color(0xFF38BDF8),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFFB8B0D4),
            textMuted = Color(0xFF7B729C)
        )
        "liquid_mercury" -> OpenStationPalette(
            themeId = "liquid_mercury",
            background = Color(0xFF0B0C0F),
            surface1 = Color(0xFF14161B),
            surface2 = Color(0xFF1D2027),
            surface3 = Color(0xFF272B34),
            border = Color(0xFF343945),
            focusBorder = Color(0xFFFFFFFF),
            accent = Color(0xFFCBD5E1),
            secondaryAccent = Color(0xFF94A3B8),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFFB4BCC8),
            textMuted = Color(0xFF747C8A)
        )
        "solar_amber" -> OpenStationPalette(
            themeId = "solar_amber",
            background = Color(0xFF110D0A),
            surface1 = Color(0xFF1A1410),
            surface2 = Color(0xFF251D17),
            surface3 = Color(0xFF31261E),
            border = Color(0xFF42342A),
            focusBorder = Color(0xFFFFFBEB),
            accent = Color(0xFFE5B96F),
            secondaryAccent = Color(0xFFF59E0B),
            textPrimary = Color(0xFFFAF6F0),
            textSecondary = Color(0xFFC8B9A6),
            textMuted = Color(0xFF8B7B69)
        )
        "deep_emerald" -> OpenStationPalette(
            themeId = "deep_emerald",
            background = Color(0xFF07110E),
            surface1 = Color(0xFF0E1C17),
            surface2 = Color(0xFF152922),
            surface3 = Color(0xFF1D372E),
            border = Color(0xFF284A3E),
            focusBorder = Color(0xFFECFDF5),
            accent = Color(0xFF34D399),
            secondaryAccent = Color(0xFF2DD4BF),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFFA7C7BA),
            textMuted = Color(0xFF6A8C7E)
        )
        else -> OpenStationPalette(
            themeId = "obsidian_gold",
            background = Color(0xFF0B0D12),
            surface1 = Color(0xFF131722),
            surface2 = Color(0xFF1B2130),
            surface3 = Color(0xFF242C3F),
            border = Color(0xFF2E374D),
            focusBorder = Color(0xFFF8FAFC),
            accent = Color(0xFF60A5FA),
            secondaryAccent = Color(0xFF38BDF8),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFFA8B3C7),
            textMuted = Color(0xFF6E7B91)
        )
    }
}

private val OpenStationTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = YandexDisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        lineHeight = 50.sp,
        letterSpacing = (-0.5).sp
    ),
    displayMedium = TextStyle(
        fontFamily = YandexDisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = YandexDisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = YandexDisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = YandexDisplayFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = YandexDisplayFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = YandexTextFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = YandexTextFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = YandexTextFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = YandexTextFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = YandexDisplayFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = YandexTextFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = YandexTextFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

private val OpenStationShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp)
)

@Composable
fun OpenStationTvTheme(
    themeId: String = LiquidGlassKit.currentThemeId,
    content: @Composable () -> Unit
) {
    val palette = paletteForTheme(themeId)
    val tvColors = darkColorScheme(
        primary = palette.accent,
        onPrimary = Color(0xFF07111F),
        primaryContainer = palette.surface3,
        onPrimaryContainer = palette.textPrimary,
        secondary = palette.secondaryAccent,
        onSecondary = Color(0xFF07111F),
        secondaryContainer = palette.surface2,
        onSecondaryContainer = palette.textPrimary,
        tertiary = palette.success,
        background = palette.background,
        onBackground = palette.textPrimary,
        surface = palette.surface1,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.surface2,
        onSurfaceVariant = palette.textSecondary,
        border = palette.border,
        error = palette.danger,
        onError = Color(0xFF1F0707)
    )
    CompositionLocalProvider(LocalOpenStationPalette provides palette) {
        MaterialTheme(
            colorScheme = tvColors,
            typography = OpenStationTypography,
            shapes = OpenStationShapes,
            content = content
        )
    }
}
