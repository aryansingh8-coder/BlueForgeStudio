package com.blueforge.studio.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blueforge.studio.engine.MeasurementEngine
import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.MeasureUnit
import com.blueforge.studio.model.ScaleConfig

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScalePresetDialog(
    currentScale: ScaleConfig,
    onSelectPreset: (ScaleConfig) -> Unit,
    onStartTwoPointCalibrate: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ForgeColors.PanelBg,
        title = { Text("Scale & Calibration", color = ForgeColors.CrispWhite, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "For exact accuracy on any PDF plan, use 2-Point Calibrate on a known wall (e.g. 10'-0\" or 3000 mm).",
                    color = ForgeColors.MutedGrey,
                    fontSize = 12.sp
                )
                Button(
                    onClick = {
                        onDismiss()
                        onStartTwoPointCalibrate()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy)
                ) {
                    Text("2-Point Quick Calibrate on Drawing", fontWeight = FontWeight.Bold)
                }

                Text("Standard Imperial & Metric Presets", color = ForgeColors.MutedGrey, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MeasurementEngine.PRESET_SCALES.forEach { preset ->
                        FilterChip(
                            selected = preset.label == currentScale.label,
                            onClick = { onSelectPreset(preset) },
                            label = { Text(preset.label, fontSize = 12.sp) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = ForgeColors.RevuBlue) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TwoPointCalibrateDialog(
    onConfirm: (String, MeasureUnit, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    var selectedUnit by remember { mutableStateOf(MeasureUnit.FT) }
    var feetFrac by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ForgeColors.PanelBg,
        title = { Text("Calibrate Known Length", color = ForgeColors.CrispWhite, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Type exact length between the 2 points. Supports feet-inches like 10'-0\" or 10'-5\", or decimals like 5.0 / 3000:",
                    color = ForgeColors.MutedGrey,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    label = { Text("e.g. 10'-0\", 10'-5\", 5.0, or 3000") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MeasureUnit.entries.forEach { u ->
                        FilterChip(
                            selected = selectedUnit == u,
                            onClick = { selectedUnit = u },
                            label = { Text(u.symbol) }
                        )
                    }
                }
                if (selectedUnit == MeasureUnit.FT) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Architectural Feet-Inches (10'-5 1/2\")", color = ForgeColors.CrispWhite, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Switch(checked = feetFrac, onCheckedChange = { feetFrac = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (MeasurementEngine.parseDistanceInput(inputText, selectedUnit) != null) {
                        onConfirm(inputText, selectedUnit, feetFrac)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy)
            ) { Text("Apply Scale", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = ForgeColors.MutedGrey) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ViewportScaleDialog(
    onConfirm: (String, ScaleConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("Detail Viewport") }
    var selected by remember { mutableStateOf(MeasurementEngine.PRESET_SCALES.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ForgeColors.PanelBg,
        title = { Text("Create Scale Viewport", color = ForgeColors.CrispWhite, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Measurements inside this box automatically use its independent scale.", color = ForgeColors.MutedGrey, fontSize = 12.sp)
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Viewport Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MeasurementEngine.PRESET_SCALES.forEach { sc ->
                        FilterChip(selected = selected.label == sc.label, onClick = { selected = sc }, label = { Text(sc.label, fontSize = 11.sp) })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, selected) },
                colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy)
            ) { Text("Create", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ForgeColors.MutedGrey) } }
    )
}

@Composable
fun VolumeDepthDialog(
    unitSymbol: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var depthText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ForgeColors.PanelBg,
        title = { Text("Volume Depth / Height", color = ForgeColors.CrispWhite, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter wall height or slab thickness in $unitSymbol (e.g. 10'-0\" or 0.15):", color = ForgeColors.MutedGrey, fontSize = 12.sp)
                OutlinedTextField(value = depthText, onValueChange = { depthText = it }, label = { Text("Depth ($unitSymbol)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(depthText) },
                colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy)
            ) { Text("Compute Volume", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ForgeColors.MutedGrey) } }
    )
}

@Composable
fun CalloutInputDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ForgeColors.PanelBg,
        title = { Text("Callout Annotation", color = ForgeColors.CrispWhite, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Enter RFI or site comment") }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text) },
                colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy)
            ) { Text("Place Callout", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ForgeColors.MutedGrey) } }
    )
}

@Composable
fun PhotoPinViewerDialog(
    pin: BlueprintAnnotation.PhotoCapturePin,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val bmp = remember(pin.imagePath) {
        runCatching { BitmapFactory.decodeFile(pin.imagePath)?.asImageBitmap() }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ForgeColors.PanelBg,
        title = { Text(pin.caption, color = ForgeColors.CrispWhite, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = pin.caption,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                } else {
                    Text("Image file not found on device.", color = ForgeColors.MutedGrey, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = onDelete,
                    border = BorderStroke(1.dp, ForgeColors.CadRed),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Delete Photo Pin", color = ForgeColors.CadRed) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = ForgeColors.RevuBlue) }
        }
    )
}

@Composable
fun AnnotationInspectorDialog(
    annotation: BlueprintAnnotation,
    onUpdateSubject: (String) -> Unit,
    onCycleStatus: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var subject by remember(annotation.id) { mutableStateOf(annotation.subject) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ForgeColors.PanelBg,
        title = { Text("Markup Properties", color = ForgeColors.CrispWhite, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("Subject / Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ForgeColors.SmokedSurface, RoundedCornerShape(10.dp))
                        .clickable { onCycleStatus() }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Status (tap to cycle)", color = ForgeColors.MutedGrey, fontSize = 12.sp)
                    Text(annotation.status.label, color = Color(annotation.status.colorHex), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = { onDelete(); onDismiss() },
                    border = BorderStroke(1.dp, ForgeColors.CadRed),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Delete Markup", color = ForgeColors.CadRed) }
            }
        },
        confirmButton = {
            Button(
                onClick = { onUpdateSubject(subject); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy)
            ) { Text("Save", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close", color = ForgeColors.MutedGrey) } }
    )
}
