package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SplitLineDarkColorScheme = darkColorScheme(
    primary = FinishCrimson,
    onPrimary = Color.White,
    primaryContainer = FinishCrimsonContainer,
    onPrimaryContainer = Color(0xFFFFD9DD),
    secondary = ElectricVolt,
    onSecondary = CarbonBlack,
    secondaryContainer = ElectricVoltContainer,
    onSecondaryContainer = ElectricVolt,
    tertiary = TelemetryCyan,
    onTertiary = CarbonBlack,
    tertiaryContainer = TelemetryCyanContainer,
    onTertiaryContainer = TelemetryCyan,
    background = CarbonBlack,
    onBackground = TextPrimary,
    surface = TrackSlate,
    onSurface = TextPrimary,
    surfaceVariant = TrackSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = CarbonBlack,
    surfaceContainerLow = TrackSlate,
    surfaceContainer = TrackSurface,
    surfaceContainerHigh = TrackSurfaceHigh,
    outline = TrackOutline,
    outlineVariant = TrackOutlineSubtle,
    error = FinishCrimson,
    onError = Color.White
)

private val SplitLineLightColorScheme = lightColorScheme(
    primary = FinishCrimsonDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9DD),
    onPrimaryContainer = FinishCrimsonDark,
    secondary = ElectricVoltDark,
    onSecondary = Color.White,
    tertiary = Color(0xFF007B8F),
    onTertiary = Color.White,
    background = DaylightBg,
    onBackground = DaylightText,
    surface = DaylightSurface,
    onSurface = DaylightText,
    surfaceVariant = DaylightSurfaceHigh,
    onSurfaceVariant = DaylightTextSub,
    outline = Color(0xFFCBD5E1)
)

@Composable
fun SplitLineTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SplitLineDarkColorScheme else SplitLineLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = SplitLineTypography,
        content = content
    )
}
