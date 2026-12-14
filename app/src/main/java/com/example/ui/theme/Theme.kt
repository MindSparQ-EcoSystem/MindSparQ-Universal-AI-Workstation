package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val MindSparqDarkColorScheme = darkColorScheme(
    primary = ElectricTeal,
    onPrimary = ObsidianNavy,
    primaryContainer = DeepTealContainer,
    onPrimaryContainer = TealIce,
    secondary = SkyCyan,
    onSecondary = ObsidianNavy,
    secondaryContainer = DeepCyanContainer,
    onSecondaryContainer = CyanIce,
    tertiary = WarmAmber,
    onTertiary = ObsidianNavy,
    tertiaryContainer = DeepAmberContainer,
    onTertiaryContainer = AmberIce,
    background = ObsidianNavy,
    onBackground = CrispIce,
    surface = MidnightSlate,
    onSurface = CrispIce,
    surfaceVariant = ElevatedSlate,
    onSurfaceVariant = CoolSlate,
    surfaceContainerLowest = ObsidianNavy,
    surfaceContainerLow = MidnightSlate,
    surfaceContainer = ElevatedSlate,
    surfaceContainerHigh = HighestSlate,
    surfaceContainerHighest = HighestSlate,
    outline = BorderSlate,
    outlineVariant = Color(0xFF1D304D),
    error = CoralError,
    onError = Color.White,
    errorContainer = CoralDarkBg,
    onErrorContainer = Color(0xFFFDA4AF),
)

private val MindSparqLightColorScheme = lightColorScheme(
    primary = DeepTeal,
    onPrimary = Color.White,
    primaryContainer = LightTealContainer,
    onPrimaryContainer = DarkTealInk,
    secondary = CeruleanBlue,
    onSecondary = Color.White,
    secondaryContainer = LightCyanContainer,
    onSecondaryContainer = DarkCyanInk,
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    background = PearlCanvas,
    onBackground = DeepNavyInk,
    surface = PureSurface,
    onSurface = DeepNavyInk,
    surfaceVariant = SoftIceContainer,
    onSurfaceVariant = SlateInk,
    surfaceContainerLowest = PureSurface,
    surfaceContainerLow = PearlCanvas,
    surfaceContainer = SoftIceContainer,
    surfaceContainerHigh = HighIceContainer,
    surfaceContainerHighest = HighIceContainer,
    outline = LightBorder,
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFE11D48),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF881337),
)

val MindSparqShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
}

@Composable
fun MindSparqTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) MindSparqDarkColorScheme else MindSparqLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MindSparqTypography,
        shapes = MindSparqShapes,
        content = content
    )
}
