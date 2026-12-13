package com.poltavalight.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ====================================================================
// PoltavaLight v3.0 — Tactile Hardware Design System
// Variant B1 (0): TE-01 Field Instrument (Teenage Engineering × Braun)
// Variant B2 (1): NTH-24 Stealth Chrono (Nothing OS × True #000000 OLED)
// ====================================================================

@Immutable
data class HardwarePalette(
    val id: Int,
    val codeName: String,
    val chassisBg: Color,
    val panelBg: Color,
    val recessedBg: Color,
    val secondaryBg: Color,
    val highlightBg: Color,
    val border: Color,
    val bevelTop: Color,
    val shadowBottom: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val powerOn: Color,
    val powerOff: Color,
    val powerSwitching: Color,
    val powerUnknown: Color,
    val accentSignal: Color,
    val ctaBg: Color,
    val ctaFg: Color,
    val ctaLip: Color,
    val isStealthOled: Boolean
)

val FieldHardwarePalette = HardwarePalette(
    id = 0,
    codeName = "TE-01",
    chassisBg = Color(0xFF141412),
    panelBg = Color(0xFF1E1E1B),
    recessedBg = Color(0xFF0A0A09),
    secondaryBg = Color(0xFF262622),
    highlightBg = Color(0xFF33332D),
    border = Color(0xFF34342E),
    bevelTop = Color(0x22FFFFFF),
    shadowBottom = Color(0xFF080807),
    textPrimary = Color(0xFFF2EFE9),
    textSecondary = Color(0xFFA09D92),
    textMuted = Color(0xFF6E6C63),
    powerOn = Color(0xFFB8FF3B),        // Phosphor Lime LED
    powerOff = Color(0xFFFF5A1F),       // Signal Industrial Orange
    powerSwitching = Color(0xFFFFB800), // Amber Warning LED
    powerUnknown = Color(0xFF858379),
    accentSignal = Color(0xFFFF5A1F),
    ctaBg = Color(0xFFF2EFE9),          // Ivory Mechanical Keycap
    ctaFg = Color(0xFF141412),
    ctaLip = Color(0xFF8E8B80),         // Physical 3D Keycap Lip
    isStealthOled = false
)

val StealthOledPalette = HardwarePalette(
    id = 1,
    codeName = "OLED",
    chassisBg = Color(0xFF000000),      // True Black AMOLED (0% screen power)
    panelBg = Color(0xFF0C0E12),
    recessedBg = Color(0xFF050608),
    secondaryBg = Color(0xFF14171F),
    highlightBg = Color(0xFF1E232E),
    border = Color(0xFF252935),
    bevelTop = Color(0x1AFFFFFF),
    shadowBottom = Color(0xFF000000),
    textPrimary = Color(0xFFF4F5F7),
    textSecondary = Color(0xFF8E95A5),
    textMuted = Color(0xFF5C6372),
    powerOn = Color(0xFF2EF29B),        // Cold Emerald Phosphor LED
    powerOff = Color(0xFFFF3B30),       // Nothing Signal Red LED
    powerSwitching = Color(0xFFFFBE2E),
    powerUnknown = Color(0xFF7B8291),
    accentSignal = Color(0xFFFF3B30),
    ctaBg = Color(0xFF151821),
    ctaFg = Color(0xFFF4F5F7),
    ctaLip = Color(0xFF2EF29B),
    isStealthOled = true
)

val LocalHardwarePalette = staticCompositionLocalOf { FieldHardwarePalette }

// Legacy token aliases preserved for binary/source compatibility
val RevolutBlack = Color(0xFF141412)
val RevolutCard = Color(0xFF1E1E1B)
val RevolutCardBorder = Color(0xFF34342E)
val RevolutSecondary = Color(0xFF262622)
val RevolutSurfaceHighlight = Color(0xFF33332D)
val RevolutTextPrimary = Color(0xFFF2EFE9)
val RevolutTextSecondary = Color(0xFFA09D92)
val RevolutTextMuted = Color(0xFF6E6C63)
val PowerOn = Color(0xFFB8FF3B)
val PowerOff = Color(0xFFFF5A1F)
val PowerSwitching = Color(0xFFFFB800)
val PowerUnknown = Color(0xFF858379)
val AccentBlue = Color(0xFFFF5A1F)
val AccentIndigo = Color(0xFFFF5A1F)
val AccentCyan = Color(0xFFB8FF3B)
val CardBorderBrush = Brush.verticalGradient(listOf(Color(0x28FFFFFF), Color(0x0AFFFFFF)))

@Composable
fun PoltavaLightTheme(
    hardwareVariant: Int = 0,
    content: @Composable () -> Unit
) {
    val palette = if (hardwareVariant == 1) StealthOledPalette else FieldHardwarePalette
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

    CompositionLocalProvider(LocalHardwarePalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography(),
            content = content
        )
    }
}
