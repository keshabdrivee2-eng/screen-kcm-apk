package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val StudioDarkColorScheme = darkColorScheme(
    primary = SignalVermilion,
    onPrimary = Color.White,
    primaryContainer = SignalVermilionContainer,
    onPrimaryContainer = SignalVermilionOnContainer,
    secondary = PhosphorMint,
    onSecondary = Color(0xFF003825),
    secondaryContainer = PhosphorMintContainer,
    onSecondaryContainer = PhosphorMintOnContainer,
    tertiary = StudioAmber,
    onTertiary = Color(0xFF3A2400),
    tertiaryContainer = StudioAmberContainer,
    onTertiaryContainer = StudioAmberOnContainer,
    background = ObsidianBackground,
    onBackground = ObsidianOnSurface,
    surface = ObsidianSurface,
    onSurface = ObsidianOnSurface,
    surfaceVariant = ObsidianSurfaceContainer,
    onSurfaceVariant = ObsidianOnSurfaceVariant,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurfaceLow,
    surfaceContainer = ObsidianSurfaceContainer,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = Color(0xFF2B3244),
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant,
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF470006),
    errorContainer = Color(0xFF5C151B),
    onErrorContainer = Color(0xFFFFDADA)
)

private val StudioLightColorScheme = lightColorScheme(
    primary = SignalVermilionDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE4E2),
    onPrimaryContainer = Color(0xFF7A120C),
    secondary = PhosphorMintDark,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7F8EA),
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = StudioAmberDark,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    background = DaylightBackground,
    onBackground = DaylightOnSurface,
    surface = DaylightSurface,
    onSurface = DaylightOnSurface,
    surfaceVariant = DaylightSurfaceContainer,
    onSurfaceVariant = DaylightOnSurfaceVariant,
    surfaceContainerLow = Color(0xFFF9FAFC),
    surfaceContainer = DaylightSurfaceContainer,
    surfaceContainerHigh = DaylightSurfaceHigh,
    outline = DaylightOutline,
    outlineVariant = Color(0xFFDDE2EC)
)

val FrameCastShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun FrameCastTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) StudioDarkColorScheme else StudioLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = FrameCastTypography,
        shapes = FrameCastShapes,
        content = content
    )
}
