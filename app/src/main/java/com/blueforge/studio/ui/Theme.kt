package com.blueforge.studio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object ForgeColors {
    val DeepNavy = Color(0xFF0A1424)
    val RevuCanvasBg = Color(0xFF131D2E)
    val SmokedGlass = Color(0xE60F1C30)
    val SmokedSurface = Color(0xCC182942)
    val PanelBg = Color(0xF20D192B)
    val GlassBorder = Color(0x38E2E8F0)
    val CrispWhite = Color(0xFFF8FAFC)
    val MutedGrey = Color(0xFF94A3B8)
    val RevuBlue = Color(0xFF38BDF8)
    val RevuAccent = Color(0xFF2196F3)
    val SteelBlue = Color(0xFF60A5FA)
    val CadRed = Color(0xFFEF4444)
    val CadAmber = Color(0xFFF59E0B)
}

private val DarkColorScheme = darkColorScheme(
    primary = ForgeColors.RevuBlue,
    onPrimary = ForgeColors.DeepNavy,
    secondary = Color(0xFF64748B),
    background = ForgeColors.DeepNavy,
    surface = Color(0xFF0F1C30),
    surfaceVariant = Color(0xFF1B2E4A),
    onBackground = ForgeColors.CrispWhite,
    onSurface = ForgeColors.CrispWhite,
    onSurfaceVariant = ForgeColors.MutedGrey
)

@Composable
fun BlueForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColorScheme, content = content)
}
