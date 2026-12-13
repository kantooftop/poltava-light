package com.poltavalight.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ====================================================================
// PALETTE: "Aurora Night" v2 (see DESIGN.md)
// ====================================================================
val RevolutBlack = Color(0xFF06070B)
val RevolutCard = Color(0xFF11131B)
val RevolutCardBorder = Color(0x14FFFFFF)
val RevolutCardBorderTop = Color(0x33FFFFFF)
val RevolutSecondary = Color(0xFF181B26)
val RevolutSurfaceHighlight = Color(0xFF262A3A)
val RevolutTextPrimary = Color(0xFFF5F7FB)
val RevolutTextSecondary = Color(0xFF9AA4B8)
val RevolutTextMuted = Color(0xFF626B80)

// Status colors
val PowerOn = Color(0xFF34E8A6)             // Mint
val PowerOnContainer = Color(0x2234E8A6)
val PowerOnGlow = Color(0x3534E8A6)

val PowerOff = Color(0xFFFF4D6D)            // Coral rose
val PowerOffContainer = Color(0x22FF4D6D)
val PowerOffGlow = Color(0x35FF4D6D)

val PowerSwitching = Color(0xFFFFB547)      // Amber
val PowerSwitchingContainer = Color(0x22FFB547)
val PowerSwitchingGlow = Color(0x35FFB547)

val PowerUnknown = Color(0xFF8B95A8)
val AccentBlue = Color(0xFF4C8DFF)
val AccentIndigo = Color(0xFF8B7CFF)
val AccentCyan = Color(0xFF38BDF8)

val PrimaryGradient = Brush.horizontalGradient(listOf(AccentIndigo, AccentCyan))

// Gradient Brushes (css-border-gradient)
val CardBorderBrush = Brush.verticalGradient(
    colors = listOf(Color(0x36FFFFFF), Color(0x0CFFFFFF))
)

val CardGlowGradientOn = Brush.radialGradient(
    colors = listOf(Color(0x2800E599), Color.Transparent)
)

val CardGlowGradientOff = Brush.radialGradient(
    colors = listOf(Color(0x28FF3366), Color.Transparent)
)

private val RevolutDarkColorScheme = darkColorScheme(
    primary = PowerOn,
    onPrimary = Color.Black,
    primaryContainer = RevolutSecondary,
    onPrimaryContainer = RevolutTextPrimary,
    secondary = RevolutSecondary,
    onSecondary = RevolutTextPrimary,
    secondaryContainer = RevolutSecondary,
    onSecondaryContainer = RevolutTextPrimary,
    background = RevolutBlack,
    onBackground = RevolutTextPrimary,
    surface = RevolutCard,
    onSurface = RevolutTextPrimary,
    surfaceVariant = RevolutSecondary,
    onSurfaceVariant = RevolutTextSecondary,
    outline = RevolutCardBorder
)

@Composable
fun PoltavaLightTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = RevolutDarkColorScheme,
        typography = Typography(),
        content = content
    )
}
