package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class StarkExtendedColors(
    val emerald: Color,
    val emeraldContainer: Color,
    val gold: Color,
    val goldContainer: Color,
    val crimson: Color,
    val crimsonContainer: Color,
    val borderSubtle: Color,
    val elevatedSurface: Color,
    val hudOpacity: Float
)

val LocalStarkColors = staticCompositionLocalOf {
    StarkExtendedColors(
        emerald = EmeraldHealthy,
        emeraldContainer = EmeraldContainer,
        gold = StarkGold,
        goldContainer = StarkGoldContainer,
        crimson = CrimsonAbort,
        crimsonContainer = CrimsonContainer,
        borderSubtle = SlateBorder,
        elevatedSurface = SlateElevated,
        hudOpacity = 0.92f
    )
}

private val StarkDarkColorScheme = darkColorScheme(
    primary = ArcCyan,
    onPrimary = ObsidianCanvas,
    primaryContainer = ArcCyanContainer,
    onPrimaryContainer = ArcCyan,
    secondary = StarkGold,
    onSecondary = ObsidianCanvas,
    secondaryContainer = StarkGoldContainer,
    onSecondaryContainer = StarkGold,
    tertiary = EmeraldHealthy,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = EmeraldContainer,
    onTertiaryContainer = EmeraldHealthy,
    background = ObsidianCanvas,
    onBackground = StarkTextPrimary,
    surface = SlateSurface,
    onSurface = StarkTextPrimary,
    surfaceVariant = SlateElevated,
    onSurfaceVariant = StarkTextSecondary,
    outline = SlateBorder,
    error = CrimsonAbort,
    onError = ObsidianCanvas,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonAbort
)

private val StarkLightColorScheme = lightColorScheme(
    primary = LightArcCyan,
    onPrimary = Color.White,
    primaryContainer = LightArcCyanContainer,
    onPrimaryContainer = LightArcCyan,
    secondary = LightStarkGold,
    onSecondary = Color.White,
    secondaryContainer = LightStarkGoldContainer,
    onSecondaryContainer = LightStarkGold,
    tertiary = LightEmerald,
    onTertiary = Color.White,
    tertiaryContainer = LightEmeraldContainer,
    onTertiaryContainer = LightEmerald,
    background = LightCanvas,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightElevated,
    onSurfaceVariant = LightTextSecondary,
    outline = LightBorder,
    error = LightCrimson,
    onError = Color.White,
    errorContainer = LightCrimsonContainer,
    onErrorContainer = LightCrimson
)

@Composable
fun MayaTheme(
    darkTheme: Boolean = true,
    hudOpacity: Float = 0.92f,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) StarkDarkColorScheme else StarkLightColorScheme
    val extended = if (darkTheme) {
        StarkExtendedColors(
            emerald = EmeraldHealthy,
            emeraldContainer = EmeraldContainer,
            gold = StarkGold,
            goldContainer = StarkGoldContainer,
            crimson = CrimsonAbort,
            crimsonContainer = CrimsonContainer,
            borderSubtle = SlateBorder,
            elevatedSurface = SlateElevated,
            hudOpacity = hudOpacity
        )
    } else {
        StarkExtendedColors(
            emerald = LightEmerald,
            emeraldContainer = LightEmeraldContainer,
            gold = LightStarkGold,
            goldContainer = LightStarkGoldContainer,
            crimson = LightCrimson,
            crimsonContainer = LightCrimsonContainer,
            borderSubtle = LightBorder,
            elevatedSurface = LightElevated,
            hudOpacity = hudOpacity
        )
    }

    CompositionLocalProvider(LocalStarkColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = StarkTypography,
            content = content
        )
    }
}
