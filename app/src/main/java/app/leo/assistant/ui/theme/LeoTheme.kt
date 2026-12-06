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
    val horizontalPadding: Dp = 16.dp,
    val verticalGap: Dp = 10.dp,
    val itemMinHeight: Dp = 50.dp,
    val cornerRadius: Dp = 6.dp,
    val reducedMotion: Boolean = false,
    val animationIntensity: AnimationIntensity = AnimationIntensity.FULL,
    val isAmoled: Boolean = false
)

val LocalLeoMetrics = staticCompositionLocalOf { LeoMetrics() }

val LeoControlShape = RoundedCornerShape(6.dp)

private fun buildLightScheme(accent: AccentColorOption): ColorScheme {
    val primary = Color(accent.primaryHex)
    val secondary = Color(accent.secondaryHex)
    val neutralSlateBg = Color(0xFFF7F8FA)
    val container = mixColors(primary, Color.White, 0.88f)
    val onContainer = mixColors(primary, Color(0xFF0F172A), 0.55f)
    return lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFEBECEF),
        onSecondaryContainer = Color(0xFF111317),
        background = neutralSlateBg,
        onBackground = Color(0xFF111317),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF111317),
        surfaceVariant = Color(0xFFEEF0F3),
        onSurfaceVariant = Color(0xFF525866),
        outline = Color(0xFFD5DAE2),
        outlineVariant = Color(0xFFE4E7EC),
        error = Color(0xFFB91C1C),
        onError = Color.White
    )
}

private fun buildDarkScheme(accent: AccentColorOption, amoled: Boolean): ColorScheme {
    val primary = when (accent) {
        AccentColorOption.GRAPHITE -> Color(0xFFA1A1AA)
        AccentColorOption.COBALT_TEAL -> Color(0xFF2DD4BF)
        AccentColorOption.CLASSIC_BLUE -> Color(0xFF60A5FA)
        AccentColorOption.WARM_AMBER -> Color(0xFFF59E0B)
        AccentColorOption.CRIMSON -> Color(0xFFF87171)
    }
    val secondary = Color(0xFF9CA3B0)
    val bg = if (amoled) Color(0xFF000000) else Color(0xFF111316)
    val surface = if (amoled) Color(0xFF0B0D0F) else Color(0xFF181B20)
    val surfaceVar = if (amoled) Color(0xFF14171C) else Color(0xFF22262D)
    val container = mixColors(Color(accent.primaryHex), surface, 0.78f)
    val onContainer = Color(0xFFF1F5F9)
    return darkColorScheme(
        primary = primary,
        onPrimary = Color(0xFF0B1114),
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = secondary,
        onSecondary = Color(0xFF111316),
        secondaryContainer = Color(0xFF22262D),
        onSecondaryContainer = Color(0xFFE5E7EB),
        background = bg,
        onBackground = Color(0xFFF1F3F6),
        surface = surface,
        onSurface = Color(0xFFF1F3F6),
        surfaceVariant = surfaceVar,
        onSurfaceVariant = Color(0xFF9CA3B0),
        outline = if (amoled) Color(0xFF262A32) else Color(0xFF2E333C),
        outlineVariant = Color(0xFF242830),
        error = Color(0xFFF87171),
        onError = Color(0xFF450A0A)
    )
}

private fun mixColors(a: Color, b: Color, weightB: Float): Color {
    val w = weightB.coerceIn(0f, 1f)
    val inv = 1f - w
    return Color(
        red = (a.red * inv + b.red * w).coerceIn(0f, 1f),
        green = (a.green * inv + b.green * w).coerceIn(0f, 1f),
        blue = (a.blue * inv + b.blue * w).coerceIn(0f, 1f),
        alpha = 1f
    )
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
            horizontalPadding = 12.dp,
            verticalGap = 6.dp,
            itemMinHeight = 44.dp,
            cornerRadius = 4.dp,
            reducedMotion = prefs.reducedMotion,
            animationIntensity = prefs.animationIntensity,
            isAmoled = amoled
        )
        UiDensity.STANDARD -> LeoMetrics(
            density = prefs.uiDensity,
            horizontalPadding = 16.dp,
            verticalGap = 10.dp,
            itemMinHeight = 50.dp,
            cornerRadius = 6.dp,
            reducedMotion = prefs.reducedMotion,
            animationIntensity = prefs.animationIntensity,
            isAmoled = amoled
        )
        UiDensity.COMFORTABLE -> LeoMetrics(
            density = prefs.uiDensity,
            horizontalPadding = 20.dp,
            verticalGap = 12.dp,
            itemMinHeight = 56.dp,
            cornerRadius = 8.dp,
            reducedMotion = prefs.reducedMotion,
            animationIntensity = prefs.animationIntensity,
            isAmoled = amoled
        )
    }

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(4.dp),
        medium = RoundedCornerShape(metrics.cornerRadius),
        large = RoundedCornerShape(metrics.cornerRadius + 2.dp),
        extraLarge = RoundedCornerShape(metrics.cornerRadius + 4.dp)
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
