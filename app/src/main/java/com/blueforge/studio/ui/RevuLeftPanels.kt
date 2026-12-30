package com.blueforge.studio.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blueforge.studio.model.DetectedPdfText
import com.blueforge.studio.model.LeftPanelTab
import com.blueforge.studio.model.ToolChestPreset
import com.blueforge.studio.model.ToolMode
import com.blueforge.studio.viewmodel.StudioUiState
import kotlin.math.roundToInt

@Composable
fun RevuSidePanelDrawer(
    state: StudioUiState,
    onClose: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onSelectPreset: (ToolChestPreset) -> Unit,
    onToggleLayer: (String) -> Unit,
    onSelectTool: (ToolMode) -> Unit,
    onOpenScaleDialog: () -> Unit,
    onUpdateFillThreshold: (Int) -> Unit,
    onUpdateGapBridge: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onFocusSearchResult: (DetectedPdfText) -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.leftPanel == LeftPanelTab.NONE) return

    Column(
        modifier = modifier
            .width(268.dp)
            .fillMaxHeight()
            .background(ForgeColors.PanelBg, RoundedCornerShape(14.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        // Panel Header (Bluebeam Revu Style)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                state.leftPanel.title.uppercase(),
                color = ForgeColors.RevuBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp
            )
            IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close Panel", tint = ForgeColors.MutedGrey, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(6.dp))

        when (state.leftPanel) {
            LeftPanelTab.THUMBNAILS -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items((0 until state.pageCount).toList()) { idx ->
                        val active = idx == state.pageIndex
                        val thumb = state.thumbnails[idx]
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (active) ForgeColors.RevuBlue.copy(0.18f) else ForgeColors.SmokedSurface, RoundedCornerShape(10.dp))
                                .border(1.dp, if (active) ForgeColors.RevuBlue else ForgeColors.GlassBorder, RoundedCornerShape(10.dp))
                                .clickable { onSelectPage(idx) }
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb.asImageBitmap(),
                                    contentDescription = "Page ${idx + 1}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(110.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(90.dp).background(Color.White.copy(0.06f), RoundedCornerShape(6.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Page ${idx + 1}", color = ForgeColors.MutedGrey, fontSize = 12.sp)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("Sheet ${idx + 1}", color = if (active) ForgeColors.RevuBlue else ForgeColors.CrispWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            LeftPanelTab.TOOL_CHEST -> {
                val grouped = state.toolChest.groupBy { it.category }
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    grouped.forEach { (cat, presets) ->
                        Text(cat.uppercase(), color = ForgeColors.MutedGrey, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        presets.forEach { preset ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ForgeColors.SmokedSurface, RoundedCornerShape(9.dp))
                                    .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(9.dp))
                                    .clickable { onSelectPreset(preset) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(11.dp).background(Color(preset.colorHex), CircleShape))
                                Spacer(Modifier.width(9.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(preset.name, color = ForgeColors.CrispWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(preset.toolMode.label, color = ForgeColors.MutedGrey, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }

            LeftPanelTab.LAYERS -> {
                if (state.pdfLayers.isEmpty()) {
                    Text(
                        "No CAD Optional Content Layers (OCG) were embedded in this PDF file.",
                        color = ForgeColors.MutedGrey,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(8.dp)
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.pdfLayers, key = { it.name }) { layer ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ForgeColors.SmokedSurface, RoundedCornerShape(9.dp))
                                    .clickable { onToggleLayer(layer.name) }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (layer.enabled) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                    contentDescription = null,
                                    tint = if (layer.enabled) ForgeColors.RevuBlue else ForgeColors.MutedGrey,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    layer.name,
                                    color = if (layer.enabled) ForgeColors.CrispWhite else ForgeColors.MutedGrey,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            LeftPanelTab.MEASUREMENTS -> {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenScaleDialog,
                        colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Calibrate / Scale (${state.docScale.label})", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    Text("ALL BLUEBEAM MEASURE TOOLS", color = ForgeColors.MutedGrey, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    val measureTools = listOf(
                        ToolMode.MEASURE_LENGTH,
                        ToolMode.MEASURE_DIMENSION,
                        ToolMode.MEASURE_AREA,
                        ToolMode.DYNAMIC_FILL,
                        ToolMode.MEASURE_PERIMETER,
                        ToolMode.MEASURE_VOLUME,
                        ToolMode.MEASURE_ANGLE,
                        ToolMode.MEASURE_COUNT,
                        ToolMode.SCALE_REGION
                    )
                    measureTools.forEach { t ->
                        val active = state.activeTool == t
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (active) ForgeColors.RevuBlue.copy(0.22f) else ForgeColors.SmokedSurface, RoundedCornerShape(9.dp))
                                .border(1.dp, if (active) ForgeColors.RevuBlue else ForgeColors.GlassBorder, RoundedCornerShape(9.dp))
                                .clickable { onSelectTool(t) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(t.label, color = if (active) ForgeColors.RevuBlue else ForgeColors.CrispWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(t.shortHint, color = ForgeColors.MutedGrey, fontSize = 10.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text("DYNAMIC FILL SETTINGS", color = ForgeColors.MutedGrey, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("Wall Sensitivity: ${state.dynamicFillThreshold}", color = ForgeColors.CrispWhite, fontSize = 11.sp)
                    Slider(
                        value = state.dynamicFillThreshold.toFloat(),
                        onValueChange = { onUpdateFillThreshold(it.roundToInt()) },
                        valueRange = 110f..230f,
                        colors = SliderDefaults.colors(thumbColor = ForgeColors.RevuBlue, activeTrackColor = ForgeColors.RevuBlue)
                    )
                    Text("Door Gap Bridge: ${state.dynamicFillGapBridge} px", color = ForgeColors.CrispWhite, fontSize = 11.sp)
                    Slider(
                        value = state.dynamicFillGapBridge.toFloat(),
                        onValueChange = { onUpdateGapBridge(it.roundToInt()) },
                        valueRange = 0f..4f,
                        steps = 3,
                        colors = SliderDefaults.colors(thumbColor = ForgeColors.RevuBlue, activeTrackColor = ForgeColors.RevuBlue)
                    )
                }
            }

            LeftPanelTab.SEARCH -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onSelectTool(ToolMode.VISUAL_SEARCH) },
                        colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.ImageSearch, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("VisualSearch Auto-Count", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        label = { Text("Search PDF Text (e.g. LIFT)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val matches = if (state.searchQuery.isBlank()) {
                        state.detectedTexts.take(30)
                    } else {
                        state.detectedTexts.filter { it.text.contains(state.searchQuery, ignoreCase = true) }
                    }
                    Text("${matches.size} text items on Sheet ${state.pageIndex + 1}", color = ForgeColors.MutedGrey, fontSize = 11.sp)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(matches, key = { it.id }) { item ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ForgeColors.SmokedSurface, RoundedCornerShape(8.dp))
                                    .clickable { onFocusSearchResult(item) }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Text(item.text, color = ForgeColors.CrispWhite, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            LeftPanelTab.NONE -> Unit
        }
    }
}
