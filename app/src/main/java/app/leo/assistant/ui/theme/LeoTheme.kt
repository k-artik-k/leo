package app.leo.assistant.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.leo.assistant.storage.AccentColorOption
import app.leo.assistant.storage.AnimationIntensity
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.ThemeMode
import app.leo.assistant.storage.UiDensity

data class LeoMetrics(
    val density: UiDensity = UiDensity.STANDARD,
    val horizontalPadding: Dp = 18.dp,
    val verticalGap: Dp = 12.dp,
    val itemMinHeight: Dp = 54.dp,
    val cornerRadius: Dp = 14.dp,
    val reducedMotion: Boolean = false,
    val animationIntensity: AnimationIntensity = AnimationIntensity.FULL,
    val isAmoled: Boolean = false
)

val LocalLeoMetrics = staticCompositionLocalOf { LeoMetrics() }

private fun buildLightScheme(accent: AccentColorOption): ColorScheme {
    val primary = Color(accent.primaryHex)
    val secondary = Color(accent.secondaryHex)
    val container = if (accent == AccentColorOption.CLASSIC_BLUE) Color(0xFFDBEAFE) else lightenColor(primary, 0.84f)
    val onContainer = if (accent == AccentColorOption.CLASSIC_BLUE) Color(0xFF1E3A8A) else Color(0xFF0F172A)
    return lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFEF3C7),
        onSecondaryContainer = Color(0xFF111827),
        background = Color(0xFFFFFFFF),
        onBackground = Color(0xFF111827),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF111827),
        surfaceVariant = Color(0xFFF3F4F6),
        onSurfaceVariant = Color(0xFF4B5563),
        outline = Color(0xFFE5E7EB),
        outlineVariant = Color(0xFFEBEEF2),
        error = Color(0xFFDC2626),
        onError = Color.White
    )
}

private fun buildDarkScheme(accent: AccentColorOption, amoled: Boolean): ColorScheme {
    val primary = if (accent == AccentColorOption.CLASSIC_BLUE) Color(0xFF60A5FA) else lightenColor(Color(accent.primaryHex), 0.30f)
    val secondary = lightenColor(Color(accent.secondaryHex), 0.20f)
    val bg = if (amoled) Color(0xFF000000) else Color(0xFF16181D)
    val surface = if (amoled) Color(0xFF0A0C10) else Color(0xFF1F222A)
    val surfaceVar = if (amoled) Color(0xFF171A21) else Color(0xFF2B2F3A)
    val container = if (accent == AccentColorOption.CLASSIC_BLUE) Color(0xFF1E3A8A) else Color(0xFF1E293B)
    val onContainer = if (accent == AccentColorOption.CLASSIC_BLUE) Color(0xFFDBEAFE) else primary
    return darkColorScheme(
        primary = primary,
        onPrimary = Color(0xFF082F49),
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = secondary,
        onSecondary = Color(0xFF1E1403),
        secondaryContainer = Color(0xFF3F3518),
        onSecondaryContainer = Color(0xFFF3F4F6),
        background = bg,
        onBackground = Color(0xFFF8FAFC),
        surface = surface,
        onSurface = Color(0xFFF8FAFC),
        surfaceVariant = surfaceVar,
        onSurfaceVariant = Color(0xFFCBD5E1),
        outline = Color(0xFF374151),
        outlineVariant = Color(0xFF2B303B),
        error = Color(0xFFFCA5A5),
        onError = Color(0xFF7F1D1D)
    )
}

private fun lightenColor(color: Color, factor: Float): Color {
    val r = color.red + (1f - color.red) * factor
    val g = color.green + (1f - color.green) * factor
    val b = color.blue + (1f - color.blue) * factor
    return Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), color.alpha)
}

private fun scaledTypography(scale: Float): Typography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = (28 * scale).sp,
        lineHeight = (34 * scale).sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = (22 * scale).sp,
        lineHeight = (28 * scale).sp,
        letterSpacing = (-0.25).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = (19 * scale).sp,
        lineHeight = (25 * scale).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = (16.5f * scale).sp,
        lineHeight = (22 * scale).sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = (15.5f * scale).sp,
        lineHeight = (22 * scale).sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = (13.5f * scale).sp,
        lineHeight = (19 * scale).sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = (13.5f * scale).sp,
        lineHeight = (18 * scale).sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = (11.5f * scale).sp,
        lineHeight = (15 * scale).sp
    )
)

@Composable
fun LeoTheme(
    prefs: LeoPreferences = LeoPreferences(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (prefs.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val amoled = prefs.themeMode == ThemeMode.AMOLED

    val context = LocalContext.current
    val colorScheme = if (prefs.useDynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (useDark) {
            val dynamic = dynamicDarkColorScheme(context)
            if (amoled) dynamic.copy(background = Color.Black, surface = Color(0xFF080A0F)) else dynamic
        } else {
            dynamicLightColorScheme(context)
        }
    } else {
        if (useDark) buildDarkScheme(prefs.accentColor, amoled) else buildLightScheme(prefs.accentColor)
    }

    val metrics = when (prefs.uiDensity) {
        UiDensity.COMPACT -> LeoMetrics(
            density = prefs.uiDensity,
            horizontalPadding = 14.dp,
            verticalGap = 8.dp,
            itemMinHeight = 46.dp,
            cornerRadius = 12.dp,
            reducedMotion = prefs.reducedMotion,
            animationIntensity = prefs.animationIntensity,
            isAmoled = amoled
        )
        UiDensity.STANDARD -> LeoMetrics(
            density = prefs.uiDensity,
            horizontalPadding = 18.dp,
            verticalGap = 12.dp,
            itemMinHeight = 54.dp,
            cornerRadius = 14.dp,
            reducedMotion = prefs.reducedMotion,
            animationIntensity = prefs.animationIntensity,
            isAmoled = amoled
        )
        UiDensity.COMFORTABLE -> LeoMetrics(
            density = prefs.uiDensity,
            horizontalPadding = 22.dp,
            verticalGap = 16.dp,
            itemMinHeight = 62.dp,
            cornerRadius = 16.dp,
            reducedMotion = prefs.reducedMotion,
            animationIntensity = prefs.animationIntensity,
            isAmoled = amoled
        )
    }

    val shapes = Shapes(
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(metrics.cornerRadius),
        large = RoundedCornerShape(metrics.cornerRadius + 4.dp)
    )

    CompositionLocalProvider(LocalLeoMetrics provides metrics) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = scaledTypography(prefs.fontScale),
            shapes = shapes,
            content = content
        )
    }
}
