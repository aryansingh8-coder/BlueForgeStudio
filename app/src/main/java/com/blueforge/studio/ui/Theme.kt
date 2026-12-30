package com.blueforge.studio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object ForgeColors {
    val DeepNavy = Color(0xFF091322)
    val SmokedGlass = Color(0xD9101E33)
    val SmokedSurface = Color(0xCC162740)
    val GlassBorder = Color(0x33E2E8F0)
    val CrispWhite = Color(0xFFF8FAFC)
    val MutedGrey = Color(0xFF94A3B8)
    val CadCyan = Color(0xFF38BDF8)
    val CadRed = Color(0xFFEF4444)
    val CadAmber = Color(0xFFF59E0B)
    val CadGreen = Color(0xFF22C55E)
}

private val DarkColorScheme = darkColorScheme(
    primary = ForgeColors.CadCyan,
    onPrimary = ForgeColors.DeepNavy,
    secondary = Color(0xFF64748B),
    background = ForgeColors.DeepNavy,
    surface = Color(0xFF101E33),
    surfaceVariant = Color(0xFF1B2E4A),
    onBackground = ForgeColors.CrispWhite,
    onSurface = ForgeColors.CrispWhite,
    onSurfaceVariant = ForgeColors.MutedGrey
)

@Composable
fun BlueForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        content = content
    )
}
