package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LanDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = MidnightAbyss,
    primaryContainer = CyanContainer,
    onPrimaryContainer = ElectricCyan,
    secondary = EmeraldMint,
    onSecondary = MidnightAbyss,
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = EmeraldMint,
    tertiary = AmberSignal,
    onTertiary = MidnightAbyss,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberSignal,
    error = CoralError,
    onError = MidnightAbyss,
    errorContainer = CoralContainer,
    onErrorContainer = CoralError,
    background = MidnightAbyss,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = SlateElevated,
    outline = SlateBorder,
    outlineVariant = Color(0xFF1F2D4A)
)

private val LanLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6F5FC),
    onPrimaryContainer = Color(0xFF003642),
    secondary = LightSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    error = LightError,
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF881337),
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = Color(0xFFCBD5E1)
)

val LanShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun LanDiscoveredTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) LanDarkColorScheme else LanLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = LanTypography,
        shapes = LanShapes,
        content = content
    )
}
