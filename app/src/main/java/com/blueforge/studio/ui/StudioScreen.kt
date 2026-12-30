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
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatColorFill
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PinDrop
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SquareFoot
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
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
import com.blueforge.studio.model.LeftPanelTab
import com.blueforge.studio.model.ToolMode
import com.blueforge.studio.viewmodel.StudioViewModel
import kotlinx.coroutines.delay

private val REVU_MARKUP_SWATCHES = listOf(
    0xFFEF4444L, // CAD Red
    0xFF38BDF8L, // Revu Cyan
    0xFF2563EBL, // Blueprint Blue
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
    onRequestExportXlsx: () -> Unit,
    onRequestExportCsv: () -> Unit,
    onRequestPickPhoto: () -> Unit
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(state.statusMessage) {
        if (state.statusMessage != null) {
            delay(3600)
            viewModel.clearStatusMessage()
        }
    }

    // Launch gallery photo picker automatically when user taps blueprint in Photo Pin mode
    LaunchedEffect(state.pendingPhotoPin) {
        if (state.pendingPhotoPin != null) {
            onRequestPickPhoto()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ForgeColors.DeepNavy)
            .statusBarsPadding()
    ) {
        if (state.pageBitmap == null) {
            RevuWelcomeView(onOpenPdf = onRequestOpenPdf)
        } else {
            // 1. Full-Screen Zero-Blur Vector Tile Blueprint Canvas
            BlueprintCanvas(
                state = state,
                onPointPlaced = viewModel::onPointPlaced,
                onFreehandCommitted = viewModel::commitFreehandStroke,
                onRequestHighResTile = viewModel::requestHighResTile,
                onZoomPercentChanged = viewModel::updateZoomPercent,
                modifier = Modifier.fillMaxSize()
            )

            // 2. Bluebeam Revu Top Command & Document Bar
            RevuTopCommandBar(
                pageIndex = state.pageIndex,
                pageCount = state.pageCount,
                scaleLabel = state.docScale.label,
                isCalibrated = state.docScale.isCalibrated,
                zoomPercent = state.zoomPercent,
                canUndo = state.canUndo,
                canRedo = state.canRedo,
                overlayActive = state.overlay.enabled,
                onOpen = onRequestOpenPdf,
                onPrevPage = { viewModel.goToPage(state.pageIndex - 1) },
                onNextPage = { viewModel.goToPage(state.pageIndex + 1) },
                onOpenScale = { viewModel.setShowScaleDialog(true) },
                onZoomOut = { viewModel.triggerZoomAction(0.75f) },
                onFitPage = { viewModel.triggerZoomAction(null) },
                onZoomIn = { viewModel.triggerZoomAction(1.35f) },
                onCompare = {
                    if (state.overlay.diffBitmap != null) viewModel.toggleOverlayEnabled()
                    else onRequestComparePdf()
                },
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onSave = onRequestSavePdf,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            )

            // 3. Bluebeam Revu Iconic Left Panel Access Strip (Thumbnails, Tool Chest, Layers, Measure, Search)
            RevuLeftPanelStrip(
                activeTab = state.leftPanel,
                onToggleTab = viewModel::toggleLeftPanel,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
            )

            // 4. Dockable Floating Left Panel Drawer (slides out right beside the strip)
            if (state.leftPanel != LeftPanelTab.NONE) {
                RevuSidePanelDrawer(
                    state = state,
                    onClose = { viewModel.toggleLeftPanel(LeftPanelTab.NONE) },
                    onSelectPage = viewModel::goToPage,
                    onSelectPreset = viewModel::applyToolChestPreset,
                    onToggleLayer = viewModel::togglePdfLayer,
                    onSelectTool = viewModel::selectTool,
                    onOpenScaleDialog = { viewModel.setShowScaleDialog(true) },
                    onUpdateFillThreshold = viewModel::setDynamicFillThreshold,
                    onUpdateGapBridge = viewModel::setDynamicFillGapBridge,
                    onSearchQueryChange = viewModel::updateSearchQuery,
                    onFocusSearchResult = viewModel::focusDetectedText,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 56.dp, top = 58.dp, bottom = 78.dp)
                )
            }

            // 5. Bluebeam Revu Right Markup & Measure Quick Tool Rail
            RevuRightToolRail(
                activeTool = state.activeTool,
                activeColorHex = state.activeColorHex,
                onSelectTool = viewModel::selectTool,
                onSelectColor = viewModel::setActiveColor,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp, top = 58.dp, bottom = 78.dp)
            )

            // 6. Red/Blue Revision Overlay Alignment Bar
            if (state.overlay.enabled) {
                RevuOverlayBar(
                    rev2Name = state.overlay.rev2FileName ?: "Rev 2",
                    offsetX = state.overlay.offsetX,
                    offsetY = state.overlay.offsetY,
                    onNudge = viewModel::nudgeOverlay,
                    onPickNew = onRequestComparePdf,
                    onClose = viewModel::clearOverlay,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 56.dp)
                )
            }

            // 7. Bluebeam Revu Bottom Status, Properties & Markups List Bar
            RevuBottomStatusBar(
                activeTool = state.activeTool,
                isCalibrated = state.docScale.isCalibrated,
                orthoEnabled = state.orthoEnabled,
                snapEnabled = state.snapEnabled,
                areaRectMode = state.areaRectMode,
                isDrawingCutout = state.isDrawingCutout,
                inProgressCount = state.inProgressPoints.size,
                hasOuter = state.pendingAreaOuter.size >= 3,
                markupCount = state.annotations.size,
                onCalibrateNow = { viewModel.selectTool(ToolMode.CALIBRATE) },
                onToggleSnap = viewModel::toggleSnap,
                onToggleOrtho = viewModel::toggleOrtho,
                onToggleRect = viewModel::toggleAreaRectMode,
                onUndoPt = viewModel::undoLastPoint,
                onCutout = viewModel::startCutoutPhase,
                onDone = viewModel::finishCurrentDrawing,
                onCancel = viewModel::cancelCurrentDrawing,
                onOpenMarkupsList = { viewModel.setShowMarkupsSheet(true) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            )
        }

        // Loading Spinner
        if (state.isLoading || state.overlay.isComputing) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(ForgeColors.SmokedGlass, RoundedCornerShape(14.dp))
                    .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(14.dp))
                    .padding(20.dp)
            ) {
                CircularProgressIndicator(color = ForgeColors.RevuBlue)
            }
        }

        // Status Notification
        state.statusMessage?.let { msg ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 78.dp, start = 16.dp, end = 16.dp),
                containerColor = Color(0xF015253D),
                contentColor = ForgeColors.CrispWhite
            ) { Text(msg, fontSize = 12.sp) }
        }

        // ── Dialogs & Sheets ──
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

        if (state.pendingVolumeDepth != null) {
            VolumeDepthDialog(
                unitSymbol = state.docScale.unit.symbol,
                onConfirm = viewModel::confirmVolumeDepth,
                onDismiss = viewModel::dismissVolumeDepth
            )
        }

        if (state.pendingCallout != null) {
            CalloutInputDialog(
                onConfirm = viewModel::confirmCallout,
                onDismiss = viewModel::dismissCallout
            )
        }

        state.pendingTextEditor?.let { pendingTxt ->
            RichTextEditorDialog(
                pending = pendingTxt,
                onConfirm = viewModel::confirmRichText,
                onNudge = if (pendingTxt.existingAnnotationId != null) viewModel::nudgeSelectedText else null,
                onDelete = pendingTxt.existingAnnotationId?.let { id -> { viewModel.deleteAnnotation(id) } },
                onDismiss = viewModel::dismissRichText
            )
        }

        state.viewingPhotoPin?.let { pin ->
            PhotoPinViewerDialog(
                pin = pin,
                onDelete = { viewModel.deleteAnnotation(pin.id) },
                onDismiss = viewModel::dismissPhotoViewer
            )
        }

        val selectedAnn = state.annotations.firstOrNull { it.id == state.selectedAnnotationId }
        if (selectedAnn != null && state.activeTool == ToolMode.PAN_SELECT && state.pendingTextEditor == null) {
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
                onExportXlsx = onRequestExportXlsx,
                onExportCsv = onRequestExportCsv,
                onDismiss = { viewModel.setShowMarkupsSheet(false) }
            )
        }
    }
}

@Composable
private fun RevuWelcomeView(onOpenPdf: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(86.dp)
                .background(ForgeColors.SmokedSurface, RoundedCornerShape(22.dp))
                .border(1.5.dp, ForgeColors.RevuBlue.copy(0.65f), RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Architecture, contentDescription = null, tint = ForgeColors.RevuBlue, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text("BlueForge Studio v2.0", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = ForgeColors.CrispWhite)
        Text("REVU EDITION", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = ForgeColors.RevuBlue, letterSpacing = 2.sp)
        Spacer(Modifier.height(10.dp))
        Text(
            "Zero-Blur Vector Zoom • Rich PDF Text Editor (24 Fonts, B/I/U/S) • Dynamic Fill • VisualSearch Auto-Count • Layers • Tool Chest • Excel .xlsx Takeoff",
            fontSize = 12.sp,
            color = ForgeColors.MutedGrey
        )
        Spacer(Modifier.height(26.dp))
        Button(
            onClick = onOpenPdf,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.RevuBlue, contentColor = ForgeColors.DeepNavy),
            modifier = Modifier.height(48.dp)
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text("Open Blueprint PDF", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun RevuTopCommandBar(
    pageIndex: Int,
    pageCount: Int,
    scaleLabel: String,
    isCalibrated: Boolean,
    zoomPercent: Int,
    canUndo: Boolean,
    canRedo: Boolean,
    overlayActive: Boolean,
    onOpen: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onOpenScale: () -> Unit,
    onZoomOut: () -> Unit,
    onFitPage: () -> Unit,
    onZoomIn: () -> Unit,
    onCompare: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ForgeColors.SmokedGlass, RoundedCornerShape(12.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(12.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        IconButton(onClick = onOpen, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = "Open", tint = ForgeColors.CrispWhite, modifier = Modifier.size(19.dp))
        }

        // Revu Scale Badge (Amber border if uncalibrated to remind user!)
        val scaleBorder = if (isCalibrated) ForgeColors.RevuBlue else ForgeColors.CadAmber
        Box(
            modifier = Modifier
                .background(scaleBorder.copy(0.16f), RoundedCornerShape(7.dp))
                .border(1.dp, scaleBorder.copy(0.75f), RoundedCornerShape(7.dp))
                .clickable { onOpenScale() }
                .padding(horizontal = 9.dp, vertical = 5.dp)
        ) {
            Text(scaleLabel, color = scaleBorder, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }

        // Crisp Zoom Controls (- | 100% Fit | +)
        IconButton(onClick = onZoomOut, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom Out", tint = ForgeColors.MutedGrey, modifier = Modifier.size(17.dp))
        }
        Box(
            modifier = Modifier
                .background(ForgeColors.SmokedSurface, RoundedCornerShape(6.dp))
                .clickable { onFitPage() }
                .padding(horizontal = 7.dp, vertical = 4.dp)
        ) {
            Text("$zoomPercent%", color = ForgeColors.CrispWhite, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        IconButton(onClick = onZoomIn, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom In", tint = ForgeColors.MutedGrey, modifier = Modifier.size(17.dp))
        }
        IconButton(onClick = onFitPage, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Rounded.FitScreen, contentDescription = "Fit Page", tint = ForgeColors.MutedGrey, modifier = Modifier.size(17.dp))
        }

        if (pageCount > 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevPage, enabled = pageIndex > 0, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Prev", tint = ForgeColors.CrispWhite, modifier = Modifier.size(17.dp))
                }
                Text("${pageIndex + 1}/$pageCount", color = ForgeColors.CrispWhite, fontSize = 11.sp)
                IconButton(onClick = onNextPage, enabled = pageIndex < pageCount - 1, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next", tint = ForgeColors.CrispWhite, modifier = Modifier.size(17.dp))
                }
            }
        }

        IconButton(onClick = onCompare, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Compare, contentDescription = "Compare", tint = if (overlayActive) ForgeColors.RevuBlue else ForgeColors.CrispWhite, modifier = Modifier.size(19.dp))
        }
        IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Undo, contentDescription = "Undo", tint = if (canUndo) ForgeColors.CrispWhite else ForgeColors.MutedGrey.copy(0.35f), modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Redo, contentDescription = "Redo", tint = if (canRedo) ForgeColors.CrispWhite else ForgeColors.MutedGrey.copy(0.35f), modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onSave, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Save, contentDescription = "Save PDF", tint = ForgeColors.RevuBlue, modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
private fun RevuLeftPanelStrip(
    activeTab: LeftPanelTab,
    onToggleTab: (LeftPanelTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = listOf(
        LeftPanelTab.THUMBNAILS to Icons.Rounded.ViewModule,
        LeftPanelTab.TOOL_CHEST to Icons.Rounded.Inventory2,
        LeftPanelTab.LAYERS to Icons.Rounded.Layers,
        LeftPanelTab.MEASUREMENTS to Icons.Rounded.SquareFoot,
        LeftPanelTab.SEARCH to Icons.Rounded.Search
    )
    Column(
        modifier = modifier
            .background(ForgeColors.SmokedGlass, RoundedCornerShape(14.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(14.dp))
            .padding(vertical = 7.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        tabs.forEach { (tab, icon) ->
            val selected = activeTab == tab
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) ForgeColors.RevuBlue.copy(0.24f) else Color.Transparent)
                    .border(if (selected) 1.dp else 0.dp, if (selected) ForgeColors.RevuBlue else Color.Transparent, RoundedCornerShape(9.dp))
                    .clickable { onToggleTab(tab) },
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = tab.title, tint = if (selected) ForgeColors.RevuBlue else ForgeColors.CrispWhite, modifier = Modifier.size(19.dp))
            }
        }
    }
}

@Composable
private fun RevuRightToolRail(
    activeTool: ToolMode,
    activeColorHex: Long,
    onSelectTool: (ToolMode) -> Unit,
    onSelectColor: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tools: List<Pair<ToolMode, ImageVector>> = listOf(
        ToolMode.PAN_SELECT to Icons.Rounded.PanTool,
        ToolMode.EDIT_PDF_TEXT to Icons.Rounded.TextFields,
        ToolMode.TEXT_BOX to Icons.Rounded.Title,
        ToolMode.MEASURE_LENGTH to Icons.Rounded.Straighten,
        ToolMode.MEASURE_AREA to Icons.Rounded.SquareFoot,
        ToolMode.DYNAMIC_FILL to Icons.Rounded.FormatColorFill,
        ToolMode.MEASURE_PERIMETER to Icons.Rounded.Timeline,
        ToolMode.MEASURE_COUNT to Icons.Rounded.PinDrop,
        ToolMode.MARKUP_CLOUD to Icons.Rounded.CloudQueue,
        ToolMode.MARKUP_CALLOUT to Icons.Rounded.Comment,
        ToolMode.MARKUP_PEN to Icons.Rounded.Edit,
        ToolMode.PHOTO_PIN to Icons.Rounded.PhotoCamera
    )

    Column(
        modifier = modifier
            .background(ForgeColors.SmokedGlass, RoundedCornerShape(14.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(14.dp))
            .verticalScroll(rememberScrollState())
            .padding(vertical = 7.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tools.forEach { (mode, icon) ->
            val selected = activeTool == mode
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) ForgeColors.RevuBlue.copy(0.24f) else Color.Transparent)
                    .border(if (selected) 1.dp else 0.dp, if (selected) ForgeColors.RevuBlue else Color.Transparent, RoundedCornerShape(9.dp))
                    .clickable { onSelectTool(mode) },
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = mode.label, tint = if (selected) ForgeColors.RevuBlue else ForgeColors.CrispWhite, modifier = Modifier.size(19.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        REVU_MARKUP_SWATCHES.forEach { hex ->
            val sel = activeColorHex == hex
            Box(
                modifier = Modifier
                    .size(if (sel) 21.dp else 17.dp)
                    .clip(CircleShape)
                    .background(Color(hex))
                    .border(if (sel) 2.dp else 1.dp, Color.White, CircleShape)
                    .clickable { onSelectColor(hex) }
            )
        }
    }
}

@Composable
private fun RevuOverlayBar(
    rev2Name: String,
    offsetX: Int,
    offsetY: Int,
    onNudge: (Int, Int) -> Unit,
    onPickNew: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(ForgeColors.SmokedGlass, RoundedCornerShape(11.dp))
            .border(1.dp, ForgeColors.RevuBlue.copy(0.55f), RoundedCornerShape(11.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text("Red=Old • Blue=$rev2Name ($offsetX,$offsetY)", color = ForgeColors.CrispWhite, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        RevuPillBtn("←", { onNudge(-4, 0) })
        RevuPillBtn("→", { onNudge(4, 0) })
        RevuPillBtn("↑", { onNudge(0, -4) })
        RevuPillBtn("↓", { onNudge(0, 4) })
        RevuPillBtn("Change", { onPickNew() })
        IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = ForgeColors.CadRed, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun RevuBottomStatusBar(
    activeTool: ToolMode,
    isCalibrated: Boolean,
    orthoEnabled: Boolean,
    snapEnabled: Boolean,
    areaRectMode: Boolean,
    isDrawingCutout: Boolean,
    inProgressCount: Int,
    hasOuter: Boolean,
    markupCount: Int,
    onCalibrateNow: () -> Unit,
    onToggleSnap: () -> Unit,
    onToggleOrtho: () -> Unit,
    onToggleRect: () -> Unit,
    onUndoPt: () -> Unit,
    onCutout: () -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    onOpenMarkupsList: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isMeasureTool = activeTool in listOf(
        ToolMode.MEASURE_LENGTH, ToolMode.MEASURE_DIMENSION, ToolMode.MEASURE_AREA,
        ToolMode.DYNAMIC_FILL, ToolMode.MEASURE_PERIMETER, ToolMode.MEASURE_VOLUME
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ForgeColors.SmokedGlass, RoundedCornerShape(13.dp))
            .border(1.dp, ForgeColors.GlassBorder, RoundedCornerShape(13.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "${activeTool.label} — ${activeTool.shortHint}",
            color = ForgeColors.MutedGrey,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(5.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Iconic Bluebeam Bottom Markups List Toggle
            Row(
                modifier = Modifier
                    .background(ForgeColors.RevuBlue.copy(0.20f), RoundedCornerShape(8.dp))
                    .border(1.dp, ForgeColors.RevuBlue.copy(0.75f), RoundedCornerShape(8.dp))
                    .clickable { onOpenMarkupsList() }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.FormatListBulleted, contentDescription = null, tint = ForgeColors.RevuBlue, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Markups ($markupCount)", color = ForgeColors.RevuBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            if (isMeasureTool && !isCalibrated) {
                RevuPillBtn("Calibrate Scale", onCalibrateNow, tint = ForgeColors.CadAmber)
            }

            if (activeTool != ToolMode.PAN_SELECT && activeTool != ToolMode.EDIT_PDF_TEXT) {
                RevuTogglePill("Snap", snapEnabled, Icons.Rounded.GpsFixed, onToggleSnap)
                RevuTogglePill("Ortho", orthoEnabled, Icons.Rounded.GridOn, onToggleOrtho)
            }

            if ((activeTool == ToolMode.MEASURE_AREA || activeTool == ToolMode.MEASURE_VOLUME) && !isDrawingCutout) {
                RevuTogglePill("Rect", areaRectMode, Icons.Rounded.CropSquare, onToggleRect)
            }
            if ((activeTool == ToolMode.MEASURE_AREA || activeTool == ToolMode.MEASURE_VOLUME) && !areaRectMode && (inProgressCount >= 3 || hasOuter)) {
                RevuTogglePill("Cutout", isDrawingCutout, Icons.Rounded.ContentCut, onCutout)
            }
            if (inProgressCount > 0) {
                RevuPillBtn("Undo Pt", onUndoPt)
            }
            if (inProgressCount >= 2 || hasOuter) {
                // Steel/Revu Blue Done button (Zero Green UI!)
                Row(
                    modifier = Modifier
                        .background(ForgeColors.RevuBlue, RoundedCornerShape(8.dp))
                        .clickable { onDone() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = ForgeColors.DeepNavy, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Done", color = ForgeColors.DeepNavy, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            if (inProgressCount > 0 || isDrawingCutout) {
                RevuPillBtn("Cancel", onCancel, tint = ForgeColors.CadRed)
            }
        }
    }
}

@Composable
private fun RevuTogglePill(label: String, active: Boolean, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .background(if (active) ForgeColors.RevuBlue.copy(0.22f) else ForgeColors.SmokedSurface, RoundedCornerShape(8.dp))
            .border(1.dp, if (active) ForgeColors.RevuBlue else ForgeColors.GlassBorder, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (active) ForgeColors.RevuBlue else ForgeColors.MutedGrey, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = if (active) ForgeColors.RevuBlue else ForgeColors.CrispWhite, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun RevuPillBtn(label: String, onClick: () -> Unit, tint: Color = ForgeColors.CrispWhite) {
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
