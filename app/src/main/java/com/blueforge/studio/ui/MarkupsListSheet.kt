package com.blueforge.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blueforge.studio.engine.MeasurementEngine
import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.ScaleConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarkupsListSheet(
    annotations: List<BlueprintAnnotation>,
    docScale: ScaleConfig,
    onJumpToPage: (Int) -> Unit,
    onCycleStatus: (String) -> Unit,
    onDelete: (String) -> Unit,
    onExportCsv: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val areas = annotations.filterIsInstance<BlueprintAnnotation.AreaMeasure>()
    val dists = annotations.filterIsInstance<BlueprintAnnotation.DistanceDim>()
    val perims = annotations.filterIsInstance<BlueprintAnnotation.PerimeterMeasure>()
    val counts = annotations.filterIsInstance<BlueprintAnnotation.CountPin>()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0E1B2E),
        contentColor = ForgeColors.CrispWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Markups List & Takeoff", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("${annotations.size} total items • Scale ${docScale.label}", fontSize = 12.sp, color = ForgeColors.MutedGrey)
                }
                Button(
                    onClick = onExportCsv,
                    colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.CadCyan, contentColor = ForgeColors.DeepNavy),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Excel CSV", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(12.dp))

            // Quick Takeoff Totals Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF162740), RoundedCornerShape(12.dp))
                    .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(12.dp))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                val totalAreaTxt = if (areas.isNotEmpty()) {
                    val u = areas.first().unit
                    MeasurementEngine.formatArea(areas.filter { it.unit == u }.sumOf { it.measureArea }, u)
                } else "0"
                val totalLenTxt = if (dists.isNotEmpty() || perims.isNotEmpty()) {
                    val u = dists.firstOrNull()?.unit ?: perims.first().unit
                    val sum = dists.filter { it.unit == u }.sumOf { it.measureValue } +
                        perims.filter { it.unit == u }.sumOf { it.measureValue }
                    MeasurementEngine.formatLength(sum, u, docScale.feetInchesFraction)
                } else "0"

                TakeoffStat("Total Area", totalAreaTxt)
                TakeoffStat("Total Length", totalLenTxt)
                TakeoffStat("Counts", "${counts.size} pcs")
            }

            Spacer(Modifier.height(12.dp))

            if (annotations.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No markups yet. Pick a measurement or markup tool on the left.", color = ForgeColors.MutedGrey, fontSize = 13.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(annotations, key = { it.id }) { ann ->
                        val valueStr = when (ann) {
                            is BlueprintAnnotation.DistanceDim -> ann.formattedText
                            is BlueprintAnnotation.AreaMeasure -> "${ann.formattedText}${if (ann.holes.isNotEmpty()) " (${ann.holes.size} cutout)" else ""}"
                            is BlueprintAnnotation.PerimeterMeasure -> ann.formattedText
                            is BlueprintAnnotation.CountPin -> "${ann.groupName} #${ann.indexNumber}"
                            is BlueprintAnnotation.RevCloud -> "Rev Cloud"
                            is BlueprintAnnotation.CalloutNote -> ann.text
                            is BlueprintAnnotation.FreehandPath -> "Freehand"
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF142338), RoundedCornerShape(10.dp))
                                .clickable {
                                    onJumpToPage(ann.page)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(Color(ann.colorHex), CircleShape)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ann.subject, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = ForgeColors.CrispWhite)
                                Text("Page ${ann.page + 1} • $valueStr", fontSize = 12.sp, color = ForgeColors.MutedGrey)
                            }
                            Box(
                                modifier = Modifier
                                    .background(Color(ann.status.colorHex).copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                                    .border(1.dp, Color(ann.status.colorHex).copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                    .clickable { onCycleStatus(ann.id) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(ann.status.label, color = Color(ann.status.colorHex), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { onDelete(ann.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = ForgeColors.MutedGrey, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TakeoffStat(title: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 11.sp, color = ForgeColors.MutedGrey)
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = ForgeColors.CadCyan)
    }
}
