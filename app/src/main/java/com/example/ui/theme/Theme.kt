package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp

private val CinemaTvShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

@Composable
fun StarCineTvTheme(
    themePreset: CinemaThemePreset = CinemaThemePreset.OBSIDIAN_GOLD,
    content: @Composable () -> Unit,
) {
    val palette = themePreset.palette
    val colorScheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.accent,
            secondary = palette.emeraldUsb,
            onSecondary = palette.onAccent,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.sidebar,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceSoft,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.divider,
            error = palette.coralAlert,
            onError = palette.onAccent,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.accent,
            secondary = palette.emeraldUsb,
            onSecondary = palette.onAccent,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.sidebar,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceSoft,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.divider,
            error = palette.coralAlert,
            onError = palette.onAccent,
        )
    }

    CompositionLocalProvider(LocalCinemaPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CinemaTypography,
            shapes = CinemaTvShapes,
            content = content,
        )
    }
}
