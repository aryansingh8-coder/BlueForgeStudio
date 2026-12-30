package com.blueforge.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatAlignLeft
import androidx.compose.material.icons.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blueforge.studio.model.ForgeFontFamily
import com.blueforge.studio.model.PendingTextEditor
import com.blueforge.studio.model.RichTextStyle
import com.blueforge.studio.model.TextAlignMode
import kotlin.math.roundToInt

private val TEXT_COLORS = listOf(
    0xFF0F172AL, // Blueprint Ink Black
    0xFFEF4444L, // CAD Red
    0xFF0284C7L, // Blueprint Blue
    0xFF1D4ED8L, // Navy Ink
    0xFF475569L, // Slate Grey
    0xFFD97706L, // Amber
    0xFF7C3AEDL, // Purple
    0xFFFFFFFFL  // Crisp White
)

private val BG_COLORS = listOf(
    0xFFFFFFFFL, // Pure White Mask (zero overlap)
    0xFFF1F5F9L, // Soft Paper Grey
    0xFFE0F2FEL, // Light Blueprint Tint
    0xFFFEF9C3L, // Soft Highlight Note
    0xFF0F172AL  // Dark Navy Badge
)

@Composable
fun RichTextEditorDialog(
    pending: PendingTextEditor,
    onConfirm: (String, RichTextStyle) -> Unit,
    onNudge: ((Float, Float) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var text by remember(pending) { mutableStateOf(pending.initialText) }
    var style by remember(pending) { mutableStateOf(pending.initialStyle) }
    var selectedCategory by remember { mutableStateOf("All") }

    val categories = listOf("All", "CAD", "Sans", "Serif", "Mono", "Display")
    val filteredFonts = remember(selectedCategory) {
        if (selectedCategory == "All") ForgeFontFamily.entries
        else ForgeFontFamily.entries.filter { it.category == selectedCategory }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ForgeColors.PanelBg,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (pending.maskRect != null) "Edit Blueprint Text" else "Rich Text Box",
                    color = ForgeColors.CrispWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
                if (onDelete != null) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete Text", tint = ForgeColors.CadRed, modifier = Modifier.size(19.dp))
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Live WYSIWYG Preview Box
                val previewDeco = when {
                    style.underline && style.strikethrough -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                    style.underline -> TextDecoration.Underline
                    style.strikethrough -> TextDecoration.LineThrough
                    else -> TextDecoration.None
                }
                val composeFamily = when (style.font.pdfBase) {
                    "TIMES" -> FontFamily.Serif
                    "COURIER" -> FontFamily.Monospace
                    else -> FontFamily.SansSerif
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (style.transparentBg) Color(0xFF1B2E4A) else Color(style.bgColorHex), RoundedCornerShape(10.dp))
                        .border(if (style.showBorder) 1.5.dp else 1.dp, if (style.showBorder) Color(style.colorHex) else ForgeColors.GlassBorder, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = text.ifEmpty { "Live Text Preview (${style.font.displayName})" },
                        color = Color(style.colorHex),
                        fontSize = style.fontSizePt.coerceIn(10f, 28f).sp,
                        fontFamily = composeFamily,
                        fontWeight = if (style.bold || style.font.defaultBold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (style.italic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = previewDeco,
                        textAlign = when (style.align) {
                            TextAlignMode.LEFT -> TextAlign.Start
                            TextAlignMode.CENTER -> TextAlign.Center
                            TextAlignMode.RIGHT -> TextAlign.End
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Multi-line Text Input
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Text Content (accurate, multi-line)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                // Formatting Row: B / I / U / S + Alignment
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormatIconToggle(Icons.Rounded.FormatBold, style.bold) { style = style.copy(bold = !style.bold) }
                    FormatIconToggle(Icons.Rounded.FormatItalic, style.italic) { style = style.copy(italic = !style.italic) }
                    FormatIconToggle(Icons.Rounded.FormatUnderlined, style.underline) { style = style.copy(underline = !style.underline) }
                    FormatIconToggle(Icons.Rounded.FormatStrikethrough, style.strikethrough) { style = style.copy(strikethrough = !style.strikethrough) }
                    Spacer(Modifier.width(6.dp))
                    FormatIconToggle(Icons.Rounded.FormatAlignLeft, style.align == TextAlignMode.LEFT) { style = style.copy(align = TextAlignMode.LEFT) }
                    FormatIconToggle(Icons.Rounded.FormatAlignCenter, style.align == TextAlignMode.CENTER) { style = style.copy(align = TextAlignMode.CENTER) }
                    FormatIconToggle(Icons.Rounded.FormatAlignRight, style.align == TextAlignMode.RIGHT) { style = style.copy(align = TextAlignMode.RIGHT) }
                }

                // Font Size Control
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Size: ${style.fontSizePt.roundToInt()} pt", color = ForgeColors.CrispWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { style = style.copy(fontSizePt = (style.fontSizePt - 1f).coerceAtLeast(6f)) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Remove, contentDescription = "-", tint = ForgeColors.RevuBlue, modifier = Modifier.size(16.dp))
                    }
                    Slider(
                        value = style.fontSizePt,
                        onValueChange = { style = style.copy(fontSizePt = it) },
                        valueRange = 6f..60f,
                        colors = SliderDefaults.colors(thumbColor = ForgeColors.RevuBlue, activeTrackColor = ForgeColors.RevuBlue),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { style = style.copy(fontSizePt = (style.fontSizePt + 1f).coerceAtMost(60f)) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Add, contentDescription = "+", tint = ForgeColors.RevuBlue, modifier = Modifier.size(16.dp))
                    }
                }

                // 24 Clean Font Picker
                Text("Font Family (${ForgeFontFamily.entries.size} Clean Fonts)", color = ForgeColors.MutedGrey, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    categories.forEach { cat ->
                        val active = selectedCategory == cat
                        Box(
                            modifier = Modifier
                                .background(if (active) ForgeColors.RevuBlue.copy(0.24f) else ForgeColors.SmokedSurface, RoundedCornerShape(7.dp))
                                .border(1.dp, if (active) ForgeColors.RevuBlue else ForgeColors.GlassBorder, RoundedCornerShape(7.dp))
                                .clickable { selectedCategory = cat }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(cat, color = if (active) ForgeColors.RevuBlue else ForgeColors.MutedGrey, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    filteredFonts.forEach { f ->
                        val selected = style.font == f
                        val ff = when (f.pdfBase) {
                            "TIMES" -> FontFamily.Serif
                            "COURIER" -> FontFamily.Monospace
                            else -> FontFamily.SansSerif
                        }
                        Box(
                            modifier = Modifier
                                .background(if (selected) ForgeColors.RevuBlue.copy(0.25f) else ForgeColors.SmokedSurface, RoundedCornerShape(8.dp))
                                .border(1.dp, if (selected) ForgeColors.RevuBlue else ForgeColors.GlassBorder, RoundedCornerShape(8.dp))
                                .clickable { style = style.copy(font = f) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                f.displayName,
                                fontFamily = ff,
                                fontWeight = if (f.defaultBold) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) ForgeColors.CrispWhite else ForgeColors.MutedGrey,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                // Text Color Swatches
                Text("Text Color", color = ForgeColors.MutedGrey, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TEXT_COLORS.forEach { hex ->
                        val sel = style.colorHex == hex
                        Box(
                            modifier = Modifier
                                .size(if (sel) 26.dp else 22.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(if (sel) 2.5.dp else 1.dp, if (sel) ForgeColors.RevuBlue else Color.White, CircleShape)
                                .clickable { style = style.copy(colorHex = hex) }
                        )
                    }
                }

                // Background Mask Color (Prevents overlapping with underlying PDF text)
                Text("Background Mask (Covers Old Text Cleanly)", color = ForgeColors.MutedGrey, fontSize = 11.sp)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BG_COLORS.forEach { hex ->
                        val sel = !style.transparentBg && style.bgColorHex == hex
                        Box(
                            modifier = Modifier
                                .size(if (sel) 26.dp else 22.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(if (sel) 2.5.dp else 1.dp, if (sel) ForgeColors.RevuBlue else ForgeColors.MutedGrey, CircleShape)
                                .clickable { style = style.copy(bgColorHex = hex, transparentBg = false) }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .background(if (style.transparentBg) ForgeColors.RevuBlue.copy(0.24f) else ForgeColors.SmokedSurface, RoundedCornerShape(7.dp))
                            .border(1.dp, if (style.transparentBg) ForgeColors.RevuBlue else ForgeColors.GlassBorder, RoundedCornerShape(7.dp))
                            .clickable { style = style.copy(transparentBg = !style.transparentBg) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("Transparent", color = ForgeColors.CrispWhite, fontSize = 11.sp)
                    }
                }

                // Rotation + Border Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(0f, 90f, 180f, 270f).forEach { deg ->
                            val sel = style.rotationDeg == deg
                            Box(
                                modifier = Modifier
                                    .background(if (sel) ForgeColors.RevuBlue.copy(0.25f) else ForgeColors.SmokedSurface, RoundedCornerShape(6.dp))
                                    .border(1.dp, if (sel) ForgeColors.RevuBlue else ForgeColors.GlassBorder, RoundedCornerShape(6.dp))
                                    .clickable { style = style.copy(rotationDeg = deg) }
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            ) {
                                Text("${deg.toInt()}°", color = ForgeColors.CrispWhite, fontSize = 11.sp)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Box Border", color = ForgeColors.MutedGrey, fontSize = 11.sp)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = style.showBorder, onCheckedChange = { style = style.copy(showBorder = it) })
                    }
                }

                // Precision Nudge Position for existing text
                if (onNudge != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Nudge Pos:", color = ForgeColors.MutedGrey, fontSize = 11.sp)
                        MiniNudgeBtn("←") { onNudge(-3f, 0f) }
                        MiniNudgeBtn("→") { onNudge(3f, 0f) }
                        MiniNudgeBtn("↑") { onNudge(0f, -3f) }
                        MiniNudgeBtn("↓") { onNudge(0f, 3f) }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text, style) },
                colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy)
            ) {
                Text("Apply Text", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = ForgeColors.MutedGrey) }
        }
    )
}

@Composable
private fun FormatIconToggle(icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) ForgeColors.RevuBlue.copy(0.28f) else ForgeColors.SmokedSurface)
            .border(1.dp, if (active) ForgeColors.RevuBlue else ForgeColors.GlassBorder, RoundedCornerShape(8.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = if (active) ForgeColors.RevuBlue else ForgeColors.CrispWhite, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun MiniNudgeBtn(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(ForgeColors.SmokedSurface, RoundedCornerShape(6.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(label, color = ForgeColors.CrispWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
