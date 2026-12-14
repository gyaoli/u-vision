package com.example.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class CinemaPalette(
    val isDark: Boolean,
    val canvas: Color,
    val sidebar: Color,
    val surfaceSoft: Color,
    val surfaceHover: Color,
    val divider: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentHover: Color,
    val onAccent: Color,
    val emeraldUsb: Color,
    val coralAlert: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val playerBackdrop: Color,
    val playerSurface: Color,
    val playerBorder: Color,
    val playerAccent: Color,
    val playerTextPrimary: Color,
    val playerTextSecondary: Color,
)

enum class CinemaThemePreset(
    val id: String,
    val displayName: String,
    val tagline: String,
    val palette: CinemaPalette,
) {
    OBSIDIAN_GOLD(
        id = "obsidian_gold",
        displayName = "幕夜银霜",
        tagline = "极简影院 · OLED 暗黑",
        palette = CinemaPalette(
            isDark = true,
            canvas = Color(0xFF0B0C0F),
            sidebar = Color(0xFF121419),
            surfaceSoft = Color(0xFF1B1E26),
            surfaceHover = Color(0xFF262A35),
            divider = Color(0xFF232732),
            accent = Color(0xFFE8ECF4),
            accentSoft = Color(0xFF222631),
            accentHover = Color(0xFFFFFFFF),
            onAccent = Color(0xFF0D0F14),
            emeraldUsb = Color(0xFF4ADE80),
            coralAlert = Color(0xFFF87171),
            textPrimary = Color(0xFFF3F5F8),
            textSecondary = Color(0xFF949BA8),
            textMuted = Color(0xFF606775),
            playerBackdrop = Color(0xFF07080A),
            playerSurface = Color(0xFF151820),
            playerBorder = Color(0xFF282D3A),
            playerAccent = Color(0xFFE8ECF4),
            playerTextPrimary = Color(0xFFF3F5F8),
            playerTextSecondary = Color(0xFF9CA3B2),
        ),
    ),

    CRIMSON_THEATER(
        id = "crimson_theater",
        displayName = "暖灰琥珀",
        tagline = "客厅私影 · 低饱和香槟金",
        palette = CinemaPalette(
            isDark = true,
            canvas = Color(0xFF11100E),
            sidebar = Color(0xFF191714),
            surfaceSoft = Color(0xFF23201C),
            surfaceHover = Color(0xFF2F2B25),
            divider = Color(0xFF2B2722),
            accent = Color(0xFFD8B37C),
            accentSoft = Color(0xFF2B241A),
            accentHover = Color(0xFFE6C696),
            onAccent = Color(0xFF17130E),
            emeraldUsb = Color(0xFF5EC29A),
            coralAlert = Color(0xFFE06D6D),
            textPrimary = Color(0xFFF5F1EB),
            textSecondary = Color(0xFFA69E93),
            textMuted = Color(0xFF70685F),
            playerBackdrop = Color(0xFF0A0908),
            playerSurface = Color(0xFF1A1815),
            playerBorder = Color(0xFF302B25),
            playerAccent = Color(0xFFD8B37C),
            playerTextPrimary = Color(0xFFF5F1EB),
            playerTextSecondary = Color(0xFFB3AAA0),
        ),
    ),

    AURORA_OCEAN(
        id = "aurora_ocean",
        displayName = "松烟墨绿",
        tagline = "静谧胶片 · 灰雾鼠尾草",
        palette = CinemaPalette(
            isDark = true,
            canvas = Color(0xFF0B1110),
            sidebar = Color(0xFF111A18),
            surfaceSoft = Color(0xFF1A2623),
            surfaceHover = Color(0xFF243430),
            divider = Color(0xFF202F2B),
            accent = Color(0xFF84C7AE),
            accentSoft = Color(0xFF182B25),
            accentHover = Color(0xFF9DD6C0),
            onAccent = Color(0xFF0B1613),
            emeraldUsb = Color(0xFF6EE7B7),
            coralAlert = Color(0xFFE57A7A),
            textPrimary = Color(0xFFEEF4F2),
            textSecondary = Color(0xFF8FA69F),
            textMuted = Color(0xFF5C736C),
            playerBackdrop = Color(0xFF070C0B),
            playerSurface = Color(0xFF131E1C),
            playerBorder = Color(0xFF243632),
            playerAccent = Color(0xFF84C7AE),
            playerTextPrimary = Color(0xFFEEF4F2),
            playerTextSecondary = Color(0xFF98B0A8),
        ),
    ),

    WARM_GALLERY(
        id = "warm_gallery",
        displayName = "暮光石板",
        tagline = "柔和中灰 · 护眼低眩暗调",
        palette = CinemaPalette(
            isDark = true,
            canvas = Color(0xFF1A1F28),
            sidebar = Color(0xFF212733),
            surfaceSoft = Color(0xFF2A3242),
            surfaceHover = Color(0xFF343E52),
            divider = Color(0xFF313A4D),
            accent = Color(0xFF7CA4FF),
            accentSoft = Color(0xFF233252),
            accentHover = Color(0xFF9BB9FF),
            onAccent = Color(0xFF0B1324),
            emeraldUsb = Color(0xFF4ADE80),
            coralAlert = Color(0xFFF87171),
            textPrimary = Color(0xFFEEF2F8),
            textSecondary = Color(0xFFA0ACC2),
            textMuted = Color(0xFF6E7B94),
            playerBackdrop = Color(0xFF0A0C10),
            playerSurface = Color(0xFF171B24),
            playerBorder = Color(0xFF2B3242),
            playerAccent = Color(0xFF7CA4FF),
            playerTextPrimary = Color(0xFFF3F5F8),
            playerTextSecondary = Color(0xFFA8B1C2),
        ),
    ),

    UVISION_GLOW(
        id = "uvision_glow",
        displayName = "霓虹星海",
        tagline = "U视界同款 · 炫彩深空蓝",
        palette = CinemaPalette(
            isDark = true,
            canvas = Color(0xFF0A0F1E),
            sidebar = Color(0xFF10182E),
            surfaceSoft = Color(0xFF182340),
            surfaceHover = Color(0xFF233259),
            divider = Color(0xFF212F52),
            accent = Color(0xFF38A3FF),
            accentSoft = Color(0xFF142A4A),
            accentHover = Color(0xFF60B8FF),
            onAccent = Color(0xFF061326),
            emeraldUsb = Color(0xFF34D399),
            coralAlert = Color(0xFFFF7A59),
            textPrimary = Color(0xFFF3F7FF),
            textSecondary = Color(0xFF99ACD0),
            textMuted = Color(0xFF64789E),
            playerBackdrop = Color(0xFF060A14),
            playerSurface = Color(0xFF11192E),
            playerBorder = Color(0xFF233256),
            playerAccent = Color(0xFF38A3FF),
            playerTextPrimary = Color(0xFFF3F7FF),
            playerTextSecondary = Color(0xFFA2B4D6),
        ),
    ),

    UVISION_PRISM(
        id = "uvision_prism",
        displayName = "星耀紫霞",
        tagline = "U视界同款 · 暗夜紫橙",
        palette = CinemaPalette(
            isDark = true,
            canvas = Color(0xFF110D1B),
            sidebar = Color(0xFF181326),
            surfaceSoft = Color(0xFF231C36),
            surfaceHover = Color(0xFF2F2647),
            divider = Color(0xFF2C2342),
            accent = Color(0xFFFF9452),
            accentSoft = Color(0xFF362226),
            accentHover = Color(0xFFFFAC78),
            onAccent = Color(0xFF1E0E05),
            emeraldUsb = Color(0xFF4ADE80),
            coralAlert = Color(0xFFFB7185),
            textPrimary = Color(0xFFF5F2FA),
            textSecondary = Color(0xFFA89EC0),
            textMuted = Color(0xFF74698E),
            playerBackdrop = Color(0xFF0A0812),
            playerSurface = Color(0xFF161124),
            playerBorder = Color(0xFF2B2242),
            playerAccent = Color(0xFFFF9452),
            playerTextPrimary = Color(0xFFF5F2FA),
            playerTextSecondary = Color(0xFFB0A6C8),
        ),
    );

    companion object {
        fun fromId(id: String?): CinemaThemePreset =
            entries.firstOrNull { it.id == id } ?: OBSIDIAN_GOLD
    }
}

val LocalCinemaPalette = staticCompositionLocalOf { CinemaThemePreset.OBSIDIAN_GOLD.palette }

// Reactive Theme Tokens (automatically switch live whenever the user picks a new CinemaThemePreset)
val CinemaCanvas: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.canvas

val CinemaSidebar: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.sidebar

val CinemaSurfaceSoft: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.surfaceSoft

val CinemaSurfaceHover: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.surfaceHover

val CinemaDivider: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.divider

val CinemaAccent: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.accent

val CinemaAccentSoft: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.accentSoft

val CinemaAccentHover: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.accentHover

val CinemaOnAccent: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.onAccent

val EmeraldUsb: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.emeraldUsb

val CoralAlert: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.coralAlert

val TextPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.textPrimary

val TextSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.textSecondary

val TextMuted: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.textMuted

// Full-Screen Video Player HUD Tokens
val PlayerBackdrop: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.playerBackdrop

val PlayerSurface: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.playerSurface

val PlayerBorder: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.playerBorder

val PlayerAccent: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.playerAccent

val PlayerTextPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.playerTextPrimary

val PlayerTextSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalCinemaPalette.current.playerTextSecondary
