package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorAlphaOutline = ObsidianBorder.copy(alpha = 0.72f)

private val CinePulseDarkColorScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = OnPureWhite,
    primaryContainer = ObsidianSurfaceVariant,
    onPrimaryContainer = TextPrimary,
    secondary = CinemaRed,
    onSecondary = PureWhite,
    secondaryContainer = CinemaTintedSurface,
    onSecondaryContainer = TextPrimary,
    tertiary = LiveEmerald,
    onTertiary = ObsidianBackground,
    tertiaryContainer = LiveEmeraldContainer,
    onTertiaryContainer = LiveEmerald,
    background = ObsidianBackground,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianSurfaceVariant,
    surfaceContainerHighest = ObsidianBorder,
    outline = ObsidianBorder,
    outlineVariant = ColorAlphaOutline,
    error = ErrorRed,
    onError = PureWhite,
    errorContainer = ErrorContainer,
    onErrorContainer = TextPrimary
)

private val CinePulseShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun CinePulseTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CinePulseDarkColorScheme,
        typography = CinePulseTypography,
        shapes = CinePulseShapes,
        content = content
    )
}
