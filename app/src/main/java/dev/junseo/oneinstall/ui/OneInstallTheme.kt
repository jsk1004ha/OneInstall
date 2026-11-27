package dev.junseo.oneinstall.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

internal val InstallAccent = Color(0xFF6D4AFF)
internal val SuccessGreen: Color
    @Composable get() = if (MaterialTheme.colorScheme.surface.luminance() < .3f) Color(0xFF54D99B) else Color(0xFF07814F)
internal val ErrorRed = Color(0xFFD92E3E)

private val LightPalette = lightColorScheme(
    primary = InstallAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF0ECFF),
    onPrimaryContainer = Color(0xFF5A35D1),
    background = Color(0xFFF6F6F9),
    onBackground = Color(0xFF202027),
    surface = Color.White,
    onSurface = Color(0xFF202027),
    surfaceVariant = Color(0xFFF6F6F9),
    onSurfaceVariant = Color(0xFF626D7B),
    surfaceContainer = Color(0xFFF9FAFB),
    surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color(0xFFF6F6F9),
    outline = Color(0xFFB0B8C1),
    outlineVariant = Color(0xFFE5E8EB),
    error = ErrorRed,
    errorContainer = Color(0xFFFFEEEE),
    onErrorContainer = Color(0xFFA51926),
)

private val DarkPalette = darkColorScheme(
    primary = Color(0xFFB6A3FF),
    onPrimary = Color(0xFF27164F),
    primaryContainer = Color(0xFF34284F),
    onPrimaryContainer = Color(0xFFC8B7FF),
    background = Color(0xFF101216),
    onBackground = Color(0xFFF6F6F9),
    surface = Color(0xFF1B1E23),
    onSurface = Color(0xFFF6F6F9),
    surfaceVariant = Color(0xFF272B33),
    onSurfaceVariant = Color(0xFFADB5C0),
    surfaceContainer = Color(0xFF22262D),
    surfaceContainerLow = Color(0xFF1B1E23),
    surfaceContainerHigh = Color(0xFF272B33),
    outline = Color(0xFF6B7684),
    outlineVariant = Color(0xFF333D4B),
    error = Color(0xFFFF8891),
    errorContainer = Color(0xFF46262B),
    onErrorContainer = Color(0xFFFFB5BA),
)

/* TDS-inspired type hierarchy, expressed in sp so Android font scaling is retained. */
private val InstallTypography = Typography(
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 40.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 35.sp, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 31.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 29.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 25.5.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.5.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 25.5.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 23.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 20.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 18.sp),
)

@Composable
fun OneInstallTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkPalette else LightPalette,
        typography = InstallTypography,
        content = content,
    )
}
