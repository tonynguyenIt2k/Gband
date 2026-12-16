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
    primary = EmeraldGlow,
    onPrimary = EmeraldDeep,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldOnContainer,
    secondary = XiaomiOrange,
    onSecondary = XiaomiOrangeDeep,
    secondaryContainer = XiaomiOrangeContainer,
    onSecondaryContainer = XiaomiOrangeOnContainer,
    tertiary = BleCyan,
    onTertiary = Color(0xFF002538),
    tertiaryContainer = BleCyanContainer,
    onTertiaryContainer = BleCyanOnContainer,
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
    surfaceContainerHighest = Color(0xFF2D3C57),
    outline = CarbonOutline,
    outlineVariant = CarbonOutlineVariant,
    error = ErrorCoral,
    onError = Color(0xFF3E000F),
    errorContainer = ErrorCoralContainer,
    onErrorContainer = Color(0xFFFFB3BE)
)

private val BandNavLightColorScheme = lightColorScheme(
    primary = EmeraldLightPrimary,
    onPrimary = Color.White,
    primaryContainer = EmeraldLightContainer,
    onPrimaryContainer = EmeraldLightOnContainer,
    secondary = XiaomiOrangeLight,
    onSecondary = Color.White,
    secondaryContainer = XiaomiOrangeLightContainer,
    onSecondaryContainer = XiaomiOrangeLightOnContainer,
    tertiary = BleBlueLight,
    onTertiary = Color.White,
    tertiaryContainer = BleBlueLightContainer,
    onTertiaryContainer = BleBlueLightOnContainer,
    background = MistBg,
    onBackground = TextPrimaryLight,
    surface = PureWhiteSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = SoftSlateSurface,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = PureWhiteSurface,
    surfaceContainerLow = Color(0xFFF8FAFD),
    surfaceContainer = SoftSlateSurface,
    surfaceContainerHigh = SoftSlateHighest,
    surfaceContainerHighest = Color(0xFFCEDAE9),
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = ErrorRedLight,
    onError = Color.White,
    errorContainer = ErrorRedLightContainer,
    onErrorContainer = Color(0xFF42000D)
)

val BandNavShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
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
