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

private val BandNavDarkColorScheme = darkColorScheme(
    primary = CompanionBlue,
    onPrimary = Color.White,
    primaryContainer = CompanionBlueContainerDark,
    onPrimaryContainer = CompanionBlueOnContainerDark,
    secondary = XiaomiOrange,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF47200D),
    onSecondaryContainer = Color(0xFFFFB596),
    tertiary = EmeraldGlow,
    onTertiary = Color(0xFF003818),
    tertiaryContainer = Color(0xFF0C3820),
    onTertiaryContainer = Color(0xFF86EFAC),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = CarbonSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = CarbonSurfaceElevated,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = CarbonSurface,
    surfaceContainer = CarbonSurfaceElevated,
    surfaceContainerHigh = CarbonSurfaceHighest,
    surfaceContainerHighest = Color(0xFF32323A),
    outline = CarbonOutline,
    outlineVariant = CarbonOutlineVariant,
    error = ErrorCoral,
    onError = Color.White,
    errorContainer = ErrorCoralContainer,
    onErrorContainer = Color(0xFFFFB3BE)
)

private val BandNavLightColorScheme = lightColorScheme(
    primary = CompanionBlueLight,
    onPrimary = Color.White,
    primaryContainer = CompanionBlueContainerLight,
    onPrimaryContainer = CompanionBlueOnContainerLight,
    secondary = XiaomiOrangeLight,
    onSecondary = Color.White,
    secondaryContainer = XiaomiOrangeLightContainer,
    onSecondaryContainer = XiaomiOrangeLightOnContainer,
    tertiary = BadgeGreen,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCFCE7),
    onTertiaryContainer = Color(0xFF052E16),
    background = MistBg,
    onBackground = TextPrimaryLight,
    surface = PureWhiteSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = SoftSlateSurface,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = PureWhiteSurface,
    surfaceContainerLow = Color(0xFFF8F8FB),
    surfaceContainer = SoftSlateSurface,
    surfaceContainerHigh = SoftSlateHighest,
    surfaceContainerHighest = Color(0xFFD2D2DC),
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = ErrorRedLight,
    onError = Color.White,
    errorContainer = ErrorRedLightContainer,
    onErrorContainer = Color(0xFF450A0A)
)

val BandNavShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun BandNavTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) BandNavDarkColorScheme else BandNavLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = BandNavTypography,
        shapes = BandNavShapes,
        content = content
    )
}
