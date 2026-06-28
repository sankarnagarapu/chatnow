package org.sankar.chatnow.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// ─── Color palette ────────────────────────────────────────────────────────────

object AppColors {
    val accent = Color(0xFF6C63FF)
    val accentPressed = Color(0xFF5A52E0)
    val accentLight = Color(0xFF8B85FF)
    val surfaceDark = Color(0xFF1E1D2E)
    val surfaceLight = Color(0xFFF7F7FC)
    val backgroundDark = Color(0xFF0F0E17)
    val backgroundLight = Color(0xFFFFFFFF)
    val onBackgroundDark = Color(0xFFEFEEFB)
    val onBackgroundLight = Color(0xFF1C1B1F)
    val onSurfaceVariantDark = Color(0xFF8B8A9B)
    val onSurfaceVariantLight = Color(0xFF6B6A7B)
    val errorDark = Color(0xFFCF6679)
    val errorLight = Color(0xFFB3261E)
}

private val ChatNowLightScheme = lightColorScheme(
    primary = AppColors.accent,
    onPrimary = Color.White,
    secondary = Color(0xFF03DAC6),
    background = AppColors.backgroundLight,
    surface = AppColors.surfaceLight,
    onBackground = AppColors.onBackgroundLight,
    onSurface = AppColors.onBackgroundLight,
    onSurfaceVariant = AppColors.onSurfaceVariantLight,
    error = AppColors.errorLight,
)

private val ChatNowDarkScheme = darkColorScheme(
    primary = AppColors.accent,
    onPrimary = Color.White,
    secondary = Color(0xFF03DAC6),
    background = AppColors.backgroundDark,
    surface = AppColors.surfaceDark,
    onBackground = AppColors.onBackgroundDark,
    onSurface = AppColors.onBackgroundDark,
    onSurfaceVariant = AppColors.onSurfaceVariantDark,
    error = AppColors.errorDark,
)

// ─── CompositionLocal ─────────────────────────────────────────────────────────

private val LocalThemeMode = staticCompositionLocalOf { ThemeMode.DEVICE }

/**
 * Provides the current [ThemeMode] through CompositionLocal so that any
 * nested composable can read it and, for example, show a "switch theme"
 * button that respects the user's choice.
 */
val CurrentThemeMode: ThemeMode
    @Composable get() = LocalThemeMode.current

// ─── AppTheme ─────────────────────────────────────────────────────────────────

@Composable
fun AppTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.DEVICE -> systemDark
    }
    val colorScheme = if (isDark) ChatNowDarkScheme else ChatNowLightScheme

    CompositionLocalProvider(LocalThemeMode provides themeMode) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}
