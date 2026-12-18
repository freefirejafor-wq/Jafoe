package com.example.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp

private val ColorAlphaOutline = ObsidianBorder.copy(alpha = 0.78f)

@OptIn(ExperimentalMaterial3Api::class)
private val CinemaGlassRippleConfiguration = RippleConfiguration(
    color = PureWhite,
    rippleAlpha = RippleAlpha(
        draggedAlpha = 0.08f,
        focusedAlpha = 0.10f,
        hoveredAlpha = 0.06f,
        pressedAlpha = 0.13f
    )
)

private val CinePulseDarkColorScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = OnPureWhite,
    primaryContainer = ObsidianSurfaceVariant,
    onPrimaryContainer = TextPrimary,
    secondary = CinemaAmber,
    onSecondary = OnPureWhite,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CinePulseTheme(
    content: @Composable () -> Unit
) {
    val frostedWhiteIndication = ripple(
        bounded = true,
        color = PureWhite.copy(alpha = 0.20f)
    )
    MaterialTheme(
        colorScheme = CinePulseDarkColorScheme,
        typography = CinePulseTypography,
        shapes = CinePulseShapes
    ) {
        CompositionLocalProvider(
            LocalRippleConfiguration provides CinemaGlassRippleConfiguration,
            LocalIndication provides frostedWhiteIndication,
            content = content
        )
    }
}
