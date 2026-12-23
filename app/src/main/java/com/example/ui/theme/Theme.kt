package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val DarkCockpitColorScheme = darkColorScheme(
    primary = AmberSignal,
    onPrimary = OnAmberSignal,
    primaryContainer = AmberSignalDim,
    onPrimaryContainer = AmberSignalLight,
    secondary = TealWave,
    onSecondary = OnTealWave,
    secondaryContainer = TealWaveDim,
    onSecondaryContainer = TealWave,
    tertiary = IndigoBook,
    onTertiary = Color(0xFF1A1033),
    tertiaryContainer = IndigoBookDim,
    onTertiaryContainer = IndigoBook,
    background = CockpitObsidian,
    onBackground = IcePrimary,
    surface = CockpitSurface,
    onSurface = IcePrimary,
    surfaceVariant = CockpitSurfaceCard,
    onSurfaceVariant = SlateSecondary,
    surfaceContainerLowest = CockpitObsidian,
    surfaceContainerLow = CockpitSurface,
    surfaceContainer = CockpitSurfaceCard,
    surfaceContainerHigh = CockpitSurfaceElevated,
    surfaceContainerHighest = Color(0xFF28303E),
    outline = CockpitBorder,
    outlineVariant = CockpitBorderSubtle,
    error = CrimsonAlert,
    onError = Color(0xFF2E0B0D),
    errorContainer = CrimsonAlertDim,
    onErrorContainer = CrimsonAlert
)

private val LightDaylightColorScheme = lightColorScheme(
    primary = DayAmber,
    onPrimary = Color.White,
    primaryContainer = DayAmberContainer,
    onPrimaryContainer = Color(0xFF3E2200),
    secondary = DayTeal,
    onSecondary = Color.White,
    secondaryContainer = DayTealContainer,
    onSecondaryContainer = Color(0xFF042F2E),
    tertiary = DayIndigo,
    onTertiary = Color.White,
    tertiaryContainer = DayIndigoContainer,
    onTertiaryContainer = Color(0xFF2E1065),
    background = DayBackground,
    onBackground = DayTextPrimary,
    surface = DaySurface,
    onSurface = DayTextPrimary,
    surfaceVariant = DaySurfaceVariant,
    onSurfaceVariant = DayTextSecondary,
    surfaceContainerLowest = DayBackground,
    surfaceContainerLow = DaySurface,
    surfaceContainer = DaySurface,
    surfaceContainerHigh = DaySurfaceVariant,
    surfaceContainerHighest = Color(0xFFDDE3EC),
    outline = DayBorder,
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

val DriveCueShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun DriveCueTheme(
    forceDarkCockpit: Boolean = false,
    useDynamicColor: Boolean = true,
    darkTheme: Boolean = if (forceDarkCockpit) true else isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkCockpitColorScheme
        else -> LightDaylightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DriveCueTypography,
        shapes = DriveCueShapes,
        content = content
    )
}
