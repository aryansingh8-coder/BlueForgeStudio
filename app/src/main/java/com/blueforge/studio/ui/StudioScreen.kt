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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Architecture
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Comment
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PinDrop
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SquareFoot
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blueforge.studio.model.ToolMode
import com.blueforge.studio.viewmodel.StudioViewModel
import kotlinx.coroutines.delay

private val MARKUP_SWATCHES = listOf(
    0xFFEF4444L, // CAD Red
    0xFF38BDF8L, // Blueprint Cyan
    0xFF22C55EL, // Site Green
    0xFFF59E0BL, // Amber
    0xFFA855F7L, // Purple
    0xFF0F172AL  // Dark Ink
)

@Composable
fun StudioScreen(
    viewModel: StudioViewModel,
    onRequestOpenPdf: () -> Unit,
    onRequestComparePdf: () -> Unit,
    onRequestSavePdf: () -> Unit,
    onRequestExportCsv: () -> Unit
) {
    val state by viewModel.state.collectAsState()

    // Auto-clear snackbar status after 3.5 seconds
    LaunchedEffect(state.statusMessage) {
        if (state.statusMessage != null) {
            delay(3500)
            viewModel.clearStatusMessage()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ForgeColors.DeepNavy)
            .statusBarsPadding()
    ) {
        if (state.pageBitmap == null) {
            WelcomeEmptyView(onOpenPdf = onRequestOpenPdf)
        } else {
            // 1. Main Full-Screen Blueprint Canvas
            BlueprintCanvas(
                state = state,
                onPointPlaced = viewModel::onPointPlaced,
                onFreehandCommitted = viewModel::commitFreehandStroke,
                modifier = Modifier.fillMaxSize()
            )

            // 2. Top Smoked-Glass Command Bar
            TopCommandBar(
                fileName = state.fileName ?: "Blueprint.pdf",
                pageIndex = state.pageIndex,
                pageCount = state.pageCount,
                scaleLabel = state.docScale.label,
                markupCount = state.annotations.size,
                canUndo = state.canUndo,
                canRedo = state.canRedo,
                overlayActive = state.overlay.enabled,
                onOpen = onRequestOpenPdf,
                onPrevPage = { viewModel.goToPage(state.pageIndex - 1) },
                onNextPage = { viewModel.goToPage(state.pageIndex + 1) },
                onOpenScale = { viewModel.setShowScaleDialog(true) },
                onCompare = {
                    if (state.overlay.diffBitmap != null) viewModel.toggleOverlayEnabled()
                    else onRequestComparePdf()
                },
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onSave = onRequestSavePdf,
                onOpenMarkups = { viewModel.setShowMarkupsSheet(true) },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )

            // 3. Left Floating Smoked-Glass CAD Tool Rail
            LeftToolRail(
                activeTool = state.activeTool,
                activeColorHex = state.activeColorHex,
                onSelectTool = viewModel::selectTool,
                onSelectColor = viewModel::setActiveColor,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 8.dp, top = 66.dp, bottom = 78.dp)
            )

            // 4. Overlay Revision Alignment Bar (when Red/Blue Overlay is ON)
            if (state.overlay.enabled) {
                OverlayAlignmentBar(
                    rev2Name = state.overlay.rev2FileName ?: "Rev 2",
                    offsetX = state.overlay.offsetX,
                    offsetY = state.overlay.offsetY,
                    onNudge = viewModel::nudgeOverlay,
                    onPickNewRev2 = onRequestComparePdf,
                    onClose = viewModel::clearOverlay,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 62.dp)
                )
            }

            // 5. Bottom Context Action Bar (CAD controls: Ortho, Snap, Rect, Cutout, Done, Cancel)
            BottomCadActionBar(
                activeTool = state.activeTool,
                orthoEnabled = state.orthoEnabled,
                snapEnabled = state.snapEnabled,
                areaRectMode = state.areaRectMode,
                isDrawingCutout = state.isDrawingCutout,
                inProgressCount = state.inProgressPoints.size,
                hasOuter = state.pendingAreaOuter.size >= 3,
                onToggleOrtho = viewModel::toggleOrtho,
                onToggleSnap = viewModel::toggleSnap,
                onToggleRect = viewModel::toggleAreaRectMode,
                onUndoPt = viewModel::undoLastPoint,
                onCutout = viewModel::startCutoutPhase,
                onDone = viewModel::finishCurrentDrawing,
                onCancel = viewModel::cancelCurrentDrawing,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            )
        }

        // Loading Indicator
        if (state.isLoading || state.overlay.isComputing) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(ForgeColors.SmokedGlass, RoundedCornerShape(16.dp))
                    .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(16.dp))
                    .padding(20.dp)
            ) {
                CircularProgressIndicator(color = ForgeColors.CadCyan)
            }
        }

        // Floating Status Banner
        state.statusMessage?.let { msg ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 68.dp, start = 16.dp, end = 16.dp),
                containerColor = Color(0xEE162740),
                contentColor = ForgeColors.CrispWhite
            ) {
                Text(msg, fontSize = 13.sp)
            }
        }

        // ── Dialogs & Bottom Sheets ──
        if (state.showScaleDialog) {
            ScalePresetDialog(
                currentScale = state.docScale,
                onSelectPreset = viewModel::applyDocumentScale,
                onStartTwoPointCalibrate = { viewModel.selectTool(ToolMode.CALIBRATE) },
                onDismiss = { viewModel.setShowScaleDialog(false) }
            )
        }

        if (state.pendingCalibration != null) {
            TwoPointCalibrateDialog(
                onConfirm = viewModel::confirmCalibration,
                onDismiss = viewModel::dismissCalibration
            )
        }

        if (state.pendingViewport != null) {
            ViewportScaleDialog(
                onConfirm = viewModel::confirmViewportScale,
                onDismiss = viewModel::dismissViewport
            )
        }

        if (state.pendingCallout != null) {
            CalloutInputDialog(
                onConfirm = viewModel::confirmCallout,
                onDismiss = viewModel::dismissCallout
            )
        }

        val selectedAnn = state.annotations.firstOrNull { it.id == state.selectedAnnotationId }
        if (selectedAnn != null && state.activeTool == ToolMode.PAN_SELECT) {
            AnnotationInspectorDialog(
                annotation = selectedAnn,
                onUpdateSubject = { viewModel.updateAnnotationSubject(selectedAnn.id, it) },
                onCycleStatus = { viewModel.cycleAnnotationStatus(selectedAnn.id) },
                onDelete = { viewModel.deleteAnnotation(selectedAnn.id) },
                onDismiss = viewModel::clearSelection
            )
        }

        if (state.showMarkupsSheet) {
            MarkupsListSheet(
                annotations = state.annotations,
                docScale = state.docScale,
                onJumpToPage = viewModel::goToPage,
                onCycleStatus = viewModel::cycleAnnotationStatus,
                onDelete = viewModel::deleteAnnotation,
                onExportCsv = onRequestExportCsv,
                onDismiss = { viewModel.setShowMarkupsSheet(false) }
            )
        }
    }
}

@Composable
private fun WelcomeEmptyView(onOpenPdf: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .background(ForgeColors.SmokedSurface, RoundedCornerShape(24.dp))
                .border(1.5.dp, ForgeColors.CadCyan.copy(alpha = 0.6f), RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Architecture,
                contentDescription = null,
                tint = ForgeColors.CadCyan,
                modifier = Modifier.size(44.dp)
            )
        }
        Spacer(Modifier.height(20.dp))
        Text("BlueForge Studio", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = ForgeColors.CrispWhite)
        Spacer(Modifier.height(6.dp))
        Text(
            "Free AEC Blueprint Takeoff, ISO /Measure PDF Saving, Multi-Scale Viewports & Red/Blue Overlay Compare",
            fontSize = 13.sp,
            color = ForgeColors.MutedGrey
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onOpenPdf,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.CadCyan, contentColor = ForgeColors.DeepNavy),
            modifier = Modifier.height(50.dp)
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text("Open Blueprint PDF", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun TopCommandBar(
    fileName: String,
    pageIndex: Int,
    pageCount: Int,
    scaleLabel: String,
    markupCount: Int,
    canUndo: Boolean,
    canRedo: Boolean,
    overlayActive: Boolean,
    onOpen: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onOpenScale: () -> Unit,
    onCompare: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    onOpenMarkups: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ForgeColors.SmokedGlass, RoundedCornerShape(14.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(14.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(onClick = onOpen, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = "Open PDF", tint = ForgeColors.CrispWhite, modifier = Modifier.size(20.dp))
        }

        // Scale Pill
        Box(
            modifier = Modifier
                .background(ForgeColors.CadCyan.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                .border(1.dp, ForgeColors.CadCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                .clickable { onOpenScale() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(scaleLabel, color = ForgeColors.CadCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }

        // Page Navigation
        if (pageCount > 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevPage, enabled = pageIndex > 0, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Prev", tint = ForgeColors.CrispWhite, modifier = Modifier.size(18.dp))
                }
                Text("${pageIndex + 1}/$pageCount", color = ForgeColors.CrispWhite, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                IconButton(onClick = onNextPage, enabled = pageIndex < pageCount - 1, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next", tint = ForgeColors.CrispWhite, modifier = Modifier.size(18.dp))
                }
            }
        }

        IconButton(onClick = onCompare, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Rounded.Compare,
                contentDescription = "Overlay Compare",
                tint = if (overlayActive) ForgeColors.CadCyan else ForgeColors.CrispWhite,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Undo, contentDescription = "Undo", tint = if (canUndo) ForgeColors.CrispWhite else ForgeColors.MutedGrey.copy(0.4f), modifier = Modifier.size(19.dp))
        }
        IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Redo, contentDescription = "Redo", tint = if (canRedo) ForgeColors.CrispWhite else ForgeColors.MutedGrey.copy(0.4f), modifier = Modifier.size(19.dp))
        }

        IconButton(onClick = onSave, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Rounded.Save, contentDescription = "Save PDF", tint = ForgeColors.CrispWhite, modifier = Modifier.size(20.dp))
        }

        // Markups List Pill
        Row(
            modifier = Modifier
                .background(ForgeColors.SmokedSurface, RoundedCornerShape(8.dp))
                .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(8.dp))
                .clickable { onOpenMarkups() }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.FormatListBulleted, contentDescription = "Markups", tint = ForgeColors.CrispWhite, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("$markupCount", color = ForgeColors.CrispWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun LeftToolRail(
    activeTool: ToolMode,
    activeColorHex: Long,
    onSelectTool: (ToolMode) -> Unit,
    onSelectColor: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tools: List<Pair<ToolMode, ImageVector>> = listOf(
        ToolMode.PAN_SELECT to Icons.Rounded.PanTool,
        ToolMode.MEASURE_DISTANCE to Icons.Rounded.Straighten,
        ToolMode.MEASURE_AREA to Icons.Rounded.SquareFoot,
        ToolMode.MEASURE_PERIMETER to Icons.Rounded.Timeline,
        ToolMode.MEASURE_COUNT to Icons.Rounded.PinDrop,
        ToolMode.SCALE_REGION to Icons.Rounded.CropSquare,
        ToolMode.MARKUP_CLOUD to Icons.Rounded.CloudQueue,
        ToolMode.MARKUP_CALLOUT to Icons.Rounded.Comment,
        ToolMode.MARKUP_PEN to Icons.Rounded.Edit
    )

    Column(
        modifier = modifier
            .background(ForgeColors.SmokedGlass, RoundedCornerShape(16.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(16.dp))
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp, horizontal = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tools.forEach { (mode, icon) ->
            val selected = activeTool == mode
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) ForgeColors.CadCyan.copy(alpha = 0.24f) else Color.Transparent)
                    .border(
                        width = if (selected) 1.dp else 0.dp,
                        color = if (selected) ForgeColors.CadCyan else Color.Transparent,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onSelectTool(mode) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = mode.label,
                    tint = if (selected) ForgeColors.CadCyan else ForgeColors.CrispWhite,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        // Compact Color Swatches
        MARKUP_SWATCHES.forEach { hex ->
            val isSelected = activeColorHex == hex
            Box(
                modifier = Modifier
                    .size(if (isSelected) 22.dp else 18.dp)
                    .clip(CircleShape)
                    .background(Color(hex))
                    .border(if (isSelected) 2.dp else 1.dp, Color.White, CircleShape)
                    .clickable { onSelectColor(hex) }
            )
        }
    }
}

@Composable
private fun OverlayAlignmentBar(
    rev2Name: String,
    offsetX: Int,
    offsetY: Int,
    onNudge: (Int, Int) -> Unit,
    onPickNewRev2: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(ForgeColors.SmokedGlass, RoundedCornerShape(12.dp))
            .border(1.dp, ForgeColors.CadCyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("Red=Old • Blue=$rev2Name ($offsetX,$offsetY)", color = ForgeColors.CrispWhite, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ActionPill("←", { onNudge(-4, 0) })
        ActionPill("→", { onNudge(4, 0) })
        ActionPill("↑", { onNudge(0, -4) })
        ActionPill("↓", { onNudge(0, 4) })
        ActionPill("Change", { onPickNewRev2() })
        IconButton(onClick = onClose, modifier = Modifier.size(26.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Close Overlay", tint = ForgeColors.CadRed, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun BottomCadActionBar(
    activeTool: ToolMode,
    orthoEnabled: Boolean,
    snapEnabled: Boolean,
    areaRectMode: Boolean,
    isDrawingCutout: Boolean,
    inProgressCount: Int,
    hasOuter: Boolean,
    onToggleOrtho: () -> Unit,
    onToggleSnap: () -> Unit,
    onToggleRect: () -> Unit,
    onUndoPt: () -> Unit,
    onCutout: () -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hint = when (activeTool) {
        ToolMode.PAN_SELECT -> "Pan & Pinch Zoom • Tap markup to inspect"
        ToolMode.CALIBRATE -> "Tap 2 endpoints of a known wall"
        ToolMode.SCALE_REGION -> "Tap 2 opposite corners for Viewport"
        ToolMode.MEASURE_DISTANCE -> when (inProgressCount) {
            0 -> "Tap Start Point (A)"
            1 -> "Tap End Point (B)"
            else -> "Tap Dimension Line Offset (C)"
        }
        ToolMode.MEASURE_AREA -> when {
            areaRectMode -> "Tap 2 opposite corners for Area"
            isDrawingCutout -> "Tap Cutout corners, then Done"
            else -> "Tap Area corners (2-finger to pan/zoom)"
        }
        ToolMode.MEASURE_PERIMETER -> "Tap Perimeter points, then Done"
        ToolMode.MEASURE_COUNT -> "Tap blueprint to drop Count pins"
        ToolMode.MARKUP_CLOUD -> "Tap 2 corners for Revision Cloud"
        ToolMode.MARKUP_CALLOUT -> if (inProgressCount == 0) "Tap Arrow Tip" else "Tap Note Position"
        ToolMode.MARKUP_PEN -> "Draw freehand • 2-finger to pan/zoom"
    }

    Column(
        modifier = modifier
            .background(ForgeColors.SmokedGlass, RoundedCornerShape(14.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(hint, color = ForgeColors.MutedGrey, fontSize = 11.sp)
        if (activeTool != ToolMode.PAN_SELECT) {
            Spacer(Modifier.height(5.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TogglePill("Snap", snapEnabled, Icons.Rounded.GpsFixed, onToggleSnap)
                TogglePill("Ortho", orthoEnabled, Icons.Rounded.GridOn, onToggleOrtho)

                if (activeTool == ToolMode.MEASURE_AREA && !isDrawingCutout) {
                    TogglePill("Rect", areaRectMode, Icons.Rounded.CropSquare, onToggleRect)
                }
                if (activeTool == ToolMode.MEASURE_AREA && !areaRectMode && (inProgressCount >= 3 || hasOuter)) {
                    TogglePill("Cutout", isDrawingCutout, Icons.Rounded.ContentCut, onCutout)
                }
                if (inProgressCount > 0) {
                    ActionPill("Undo Pt", onUndoPt)
                }
                if (inProgressCount >= 2 || hasOuter) {
                    Row(
                        modifier = Modifier
                            .background(ForgeColors.CadGreen.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                            .border(1.dp, ForgeColors.CadGreen, RoundedCornerShape(8.dp))
                            .clickable { onDone() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = ForgeColors.CadGreen, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Done", color = ForgeColors.CadGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (inProgressCount > 0 || isDrawingCutout) {
                    ActionPill("Cancel", onCancel, tint = ForgeColors.CadRed)
                }
            }
        }
    }
}

@Composable
private fun TogglePill(label: String, active: Boolean, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .background(if (active) ForgeColors.CadCyan.copy(alpha = 0.22f) else ForgeColors.SmokedSurface, RoundedCornerShape(8.dp))
            .border(1.dp, if (active) ForgeColors.CadCyan else ForgeColors.GlassBorder, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (active) ForgeColors.CadCyan else ForgeColors.MutedGrey, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = if (active) ForgeColors.CadCyan else ForgeColors.CrispWhite, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ActionPill(label: String, onClick: () -> Unit, tint: Color = ForgeColors.CrispWhite) {
    Box(
        modifier = Modifier
            .background(ForgeColors.SmokedSurface, RoundedCornerShape(8.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
