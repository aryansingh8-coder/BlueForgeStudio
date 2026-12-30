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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
    onExportXlsx: () -> Unit,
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
        containerColor = ForgeColors.PanelBg,
        contentColor = ForgeColors.CrispWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Markups List & Takeoff", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("${annotations.size} items • ${docScale.label}", fontSize = 11.sp, color = ForgeColors.MutedGrey)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onExportCsv,
                        shape = RoundedCornerShape(9.dp)
                    ) {
                        Text("CSV", color = ForgeColors.CrispWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onExportXlsx,
                        colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy),
                        shape = RoundedCornerShape(9.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Excel .xlsx", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ForgeColors.SmokedSurface, RoundedCornerShape(11.dp))
                    .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(11.dp))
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
                TakeoffStat("Count Pins", "${counts.size} pcs")
            }

            Spacer(Modifier.height(10.dp))

            if (annotations.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    Text("No markups yet. Select any tool on the right rail.", color = ForgeColors.MutedGrey, fontSize = 12.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(annotations, key = { it.id }) { ann ->
                        val valueStr = when (ann) {
                            is BlueprintAnnotation.DistanceDim -> ann.formattedText
                            is BlueprintAnnotation.AreaMeasure -> "${ann.formattedText}${if (ann.holes.isNotEmpty()) " (${ann.holes.size} cutout)" else ""}"
                            is BlueprintAnnotation.PerimeterMeasure -> ann.formattedText
                            is BlueprintAnnotation.AngleMeasure -> ann.formattedText
                            is BlueprintAnnotation.CountPin -> "${ann.groupName} #${ann.indexNumber}"
                            is BlueprintAnnotation.RevCloud -> "Revision Cloud"
                            is BlueprintAnnotation.CalloutNote -> ann.text
                            is BlueprintAnnotation.TextMarkup -> "${ann.text} (${ann.style.font.displayName})"
                            is BlueprintAnnotation.StampMarkup -> ann.stampTitle
                            is BlueprintAnnotation.HighlightPath -> "Highlight"
                            is BlueprintAnnotation.FreehandPath -> "Pen Markup"
                            is BlueprintAnnotation.PhotoCapturePin -> "Photo: ${ann.caption}"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ForgeColors.SmokedSurface, RoundedCornerShape(9.dp))
                                .clickable { onJumpToPage(ann.page); onDismiss() }
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(9.dp).background(Color(ann.colorHex), CircleShape))
                            Spacer(Modifier.width(9.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ann.subject, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ForgeColors.CrispWhite)
                                Text("Sheet ${ann.page + 1} • $valueStr", fontSize = 11.sp, color = ForgeColors.MutedGrey)
                            }
                            Box(
                                modifier = Modifier
                                    .background(Color(ann.status.colorHex).copy(0.18f), RoundedCornerShape(7.dp))
                                    .border(1.dp, Color(ann.status.colorHex).copy(0.6f), RoundedCornerShape(7.dp))
                                    .clickable { onCycleStatus(ann.id) }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(ann.status.label, color = Color(ann.status.colorHex), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { onDelete(ann.id) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = ForgeColors.MutedGrey, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun TakeoffStat(title: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 10.sp, color = ForgeColors.MutedGrey)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ForgeColors.RevuBlue)
    }
}
