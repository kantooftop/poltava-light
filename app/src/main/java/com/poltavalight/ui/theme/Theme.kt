package com.poltavalight.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// ====================================================================
// PoltavaLight v3.1 — TE-01 Field Instrument Palette (Teenage Eng. × Braun)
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
val LocalTe01Palette = staticCompositionLocalOf { FieldHardwarePalette }

private val Te01ColorScheme = darkColorScheme(
    primary = FieldHardwarePalette.powerOn,
    onPrimary = Color.Black,
    primaryContainer = FieldHardwarePalette.secondaryBg,
    onPrimaryContainer = FieldHardwarePalette.textPrimary,
    secondary = FieldHardwarePalette.secondaryBg,
    onSecondary = FieldHardwarePalette.textPrimary,
    background = FieldHardwarePalette.chassisBg,
    onBackground = FieldHardwarePalette.textPrimary,
    surface = FieldHardwarePalette.panelBg,
    onSurface = FieldHardwarePalette.textPrimary,
    surfaceVariant = FieldHardwarePalette.secondaryBg,
    onSurfaceVariant = FieldHardwarePalette.textSecondary,
    outline = FieldHardwarePalette.border
)

@Composable
fun PoltavaLightTheme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalTe01Palette provides FieldHardwarePalette) {
        MaterialTheme(
            colorScheme = Te01ColorScheme,
            typography = Typography(),
            content = content
        )
    }
}
