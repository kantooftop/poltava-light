package com.poltavalight.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.poltavalight.data.HardwareThemeMode

// ====================================================================
// PoltavaLight v4.0 — Dual Tactile Hardware Design System (DESIGN.md)
// 1. TE-01 Field Instrument (Teenage Engineering x Braun Matte Graphite)
// 2. NTH-24 Stealth Chrono (Nothing OS x True #000000 AMOLED 0% Blackout Saver)
// ====================================================================

@Immutable
data class Te01Palette(
    val chassisBg: Color = Color(0xFF141412),
    val panelBg: Color = Color(0xFF1E1E1B),
    val recessedBg: Color = Color(0xFF0A0A09),
    val secondaryBg: Color = Color(0xFF262622),
    val highlightBg: Color = Color(0xFF33332D),
    val border: Color = Color(0xFF34342E),
    val bevelTop: Color = Color(0x22FFFFFF),
    val textPrimary: Color = Color(0xFFF2EFE9),
    val textSecondary: Color = Color(0xFFA09D92),
    val textMuted: Color = Color(0xFF6E6C63),
    val powerOn: Color = Color(0xFFB8FF3B),        // Phosphor Lime LED
    val powerOff: Color = Color(0xFFFF5A1F),       // Signal Industrial Orange
    val powerSwitching: Color = Color(0xFFFFB800), // Amber Warning LED
    val powerUnknown: Color = Color(0xFF858379),
    val accentSignal: Color = Color(0xFFFF5A1F),
    val ctaBg: Color = Color(0xFFF2EFE9),          // Ivory Mechanical Keycap
    val ctaFg: Color = Color(0xFF141412),
    val ctaLip: Color = Color(0xFF8E8B80)          // 3D Bottom Bevel Lip
)

val FieldHardwarePalette = Te01Palette()

val Nth24StealthPalette = Te01Palette(
    chassisBg = Color(0xFF000000),      // Pure 0% pixel power AMOLED Black
    panelBg = Color(0xFF0C0E12),        // Smoked Carbon Module
    recessedBg = Color(0xFF050608),     // Deep OLED Well
    secondaryBg = Color(0xFF141820),
    highlightBg = Color(0xFF1F2532),
    border = Color(0xFF1F2430),
    bevelTop = Color(0x1FFFFFFF),
    textPrimary = Color(0xFFF4F6FA),
    textSecondary = Color(0xFF96A0B2),
    textMuted = Color(0xFF606A7C),
    powerOn = Color(0xFF2EF29B),        // Emerald Phosphor LED
    powerOff = Color(0xFFFF3B30),       // Nothing Signal Red
    powerSwitching = Color(0xFFFFB800), // Tactical Amber
    powerUnknown = Color(0xFF687285),
    accentSignal = Color(0xFFFF3B30),
    ctaBg = Color(0xFFEFF3F8),          // Ceramic White Keycap
    ctaFg = Color(0xFF050608),
    ctaLip = Color(0xFF687285)
)

val LocalTe01Palette = staticCompositionLocalOf { FieldHardwarePalette }
val LocalHardwareThemeMode = staticCompositionLocalOf { HardwareThemeMode.TE01_FIELD }

@Composable
fun PoltavaLightTheme(
    themeMode: HardwareThemeMode = HardwareThemeMode.TE01_FIELD,
    content: @Composable () -> Unit
) {
    val palette = when (themeMode) {
        HardwareThemeMode.TE01_FIELD -> FieldHardwarePalette
        HardwareThemeMode.NTH24_OLED -> Nth24StealthPalette
    }

    val colorScheme = darkColorScheme(
        primary = palette.powerOn,
        onPrimary = Color.Black,
        primaryContainer = palette.secondaryBg,
        onPrimaryContainer = palette.textPrimary,
        secondary = palette.secondaryBg,
        onSecondary = palette.textPrimary,
        background = palette.chassisBg,
        onBackground = palette.textPrimary,
        surface = palette.panelBg,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.secondaryBg,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.border
    )

    CompositionLocalProvider(
        LocalTe01Palette provides palette,
        LocalHardwareThemeMode provides themeMode
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography(),
            content = content
        )
    }
}
