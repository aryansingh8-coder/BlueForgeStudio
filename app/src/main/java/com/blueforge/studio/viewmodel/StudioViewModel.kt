package com.blueforge.studio.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.blueforge.studio.engine.ExportEngine
import com.blueforge.studio.engine.MeasurementEngine
import com.blueforge.studio.engine.PdfBlueprintEngine
import com.blueforge.studio.engine.PdfSaverEngine
import com.blueforge.studio.engine.SmartCadEngine
import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.DetectedPdfText
import com.blueforge.studio.model.HighResTile
import com.blueforge.studio.model.LeftPanelTab
import com.blueforge.studio.model.MeasureUnit
import com.blueforge.studio.model.OverlayCompareState
import com.blueforge.studio.model.PdfLayerItem
import com.blueforge.studio.model.PdfPoint
import com.blueforge.studio.model.PdfRect
import com.blueforge.studio.model.PendingCalibration
import com.blueforge.studio.model.PendingCallout
import com.blueforge.studio.model.PendingPhotoPin
import com.blueforge.studio.model.PendingTextEditor
import com.blueforge.studio.model.PendingViewport
import com.blueforge.studio.model.PendingVolumeDepth
import com.blueforge.studio.model.RichTextStyle
import com.blueforge.studio.model.ScaleConfig
import com.blueforge.studio.model.ScaleRegion
import com.blueforge.studio.model.ToolChestPreset
import com.blueforge.studio.model.ToolMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class StudioUiState(
    val fileName: String? = null,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val pageWidthPt: Float = 612f,
    val pageHeightPt: Float = 792f,
    val pageBitmap: Bitmap? = null,
    val highResTile: HighResTile? = null,
    val thumbnails: Map<Int, Bitmap> = emptyMap(),
    val zoomPercent: Int = 100,
    val zoomTrigger: Int = 0,
    val requestedZoomFactor: Float? = null,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,

    // Revu Left Panel & Tools
    val leftPanel: LeftPanelTab = LeftPanelTab.NONE,
    val activeTool: ToolMode = ToolMode.PAN_SELECT,
    val activeColorHex: Long = 0xFFEF4444,
    val activeStampTitle: String = "APPROVED",
    val orthoEnabled: Boolean = false,
    val snapEnabled: Boolean = true,
    val areaRectMode: Boolean = false,
    val countGroupName: String = "Fixture",
    val dynamicFillThreshold: Int = 185,
    val dynamicFillGapBridge: Int = 1,

    // PDF Extracted Text & OCG Layers
    val detectedTexts: List<DetectedPdfText> = emptyList(),
    val searchQuery: String = "",
    val highlightedTextId: String? = null,
    val pdfLayers: List<PdfLayerItem> = emptyList(),

    // Tool Chest Presets
    val toolChest: List<ToolChestPreset> = defaultToolChest(),

    // Measurements & Markups
    val docScale: ScaleConfig = MeasurementEngine.DEFAULT_SCALE,
    val regions: List<ScaleRegion> = emptyList(),
    val annotations: List<BlueprintAnnotation> = emptyList(),
    val selectedAnnotationId: String? = null,

    // Drawing Buffers
    val inProgressPoints: List<PdfPoint> = emptyList(),
    val isDrawingCutout: Boolean = false,
    val pendingAreaOuter: List<PdfPoint> = emptyList(),
    val pendingAreaHoles: List<List<PdfPoint>> = emptyList(),

    // Dialogs & Sheets
    val pendingCalibration: PendingCalibration? = null,
    val pendingViewport: PendingViewport? = null,
    val pendingCallout: PendingCallout? = null,
    val pendingTextEditor: PendingTextEditor? = null,
    val pendingVolumeDepth: PendingVolumeDepth? = null,
    val pendingPhotoPin: PendingPhotoPin? = null,
    val viewingPhotoPin: BlueprintAnnotation.PhotoCapturePin? = null,
    val showScaleDialog: Boolean = false,
    val showMarkupsSheet: Boolean = false,

    // Red/Blue Overlay Compare
    val overlay: OverlayCompareState = OverlayCompareState(),

    val canUndo: Boolean = false,
    val canRedo: Boolean = false
)

fun defaultToolChest(): List<ToolChestPreset> = listOf(
    ToolChestPreset(name = "Wall Length (Red)", category = "Measure", toolMode = ToolMode.MEASURE_LENGTH, colorHex = 0xFFEF4444),
    ToolChestPreset(name = "Room Area (Cyan)", category = "Measure", toolMode = ToolMode.MEASURE_AREA, colorHex = 0xFF38BDF8),
    ToolChestPreset(name = "Dynamic Room Fill", category = "Measure", toolMode = ToolMode.DYNAMIC_FILL, colorHex = 0xFF38BDF8),
    ToolChestPreset(name = "MEP Perimeter", category = "Measure", toolMode = ToolMode.MEASURE_PERIMETER, colorHex = 0xFFF59E0B),
    ToolChestPreset(name = "Door Count Pin", category = "Count", toolMode = ToolMode.MEASURE_COUNT, colorHex = 0xFFF59E0B, tag = "Door"),
    ToolChestPreset(name = "Column Count Pin", category = "Count", toolMode = ToolMode.MEASURE_COUNT, colorHex = 0xFFEF4444, tag = "Column"),
    ToolChestPreset(name = "Light Fixture Pin", category = "Count", toolMode = ToolMode.MEASURE_COUNT, colorHex = 0xFF38BDF8, tag = "Fixture"),
    ToolChestPreset(name = "Revision Cloud", category = "Review", toolMode = ToolMode.MARKUP_CLOUD, colorHex = 0xFFEF4444),
    ToolChestPreset(name = "RFI Callout", category = "Review", toolMode = ToolMode.MARKUP_CALLOUT, colorHex = 0xFF38BDF8),
    ToolChestPreset(name = "Yellow Highlight", category = "Review", toolMode = ToolMode.MARKUP_HIGHLIGHT, colorHex = 0xFFFACC15),
    ToolChestPreset(name = "APPROVED", category = "Stamps", toolMode = ToolMode.STAMP, colorHex = 0xFF38BDF8, tag = "APPROVED"),
    ToolChestPreset(name = "REVISED", category = "Stamps", toolMode = ToolMode.STAMP, colorHex = 0xFFEF4444, tag = "REVISED"),
    ToolChestPreset(name = "FOR REVIEW", category = "Stamps", toolMode = ToolMode.STAMP, colorHex = 0xFFF59E0B, tag = "FOR REVIEW"),
    ToolChestPreset(name = "RFI REQUIRED", category = "Stamps", toolMode = ToolMode.STAMP, colorHex = 0xFFEF4444, tag = "RFI REQUIRED"),
    ToolChestPreset(name = "AS-BUILT", category = "Stamps", toolMode = ToolMode.STAMP, colorHex = 0xFF60A5FA, tag = "AS-BUILT")
)

class StudioViewModel(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val pdfEngine = PdfBlueprintEngine()

    private val _state = MutableStateFlow(StudioUiState())
    val state: StateFlow<StudioUiState> = _state.asStateFlow()

    private var primaryCacheFile: File? = null
    private var activeRenderFile: File? = null
    private var compareCacheFile: File? = null
    private var rev2PageBitmap: Bitmap? = null
    private var tileJob: Job? = null

    private val undoStack = ArrayDeque<List<BlueprintAnnotation>>()
    private val redoStack = ArrayDeque<List<BlueprintAnnotation>>()

    init {
        PdfSaverEngine.init(appContext)
    }

    fun openPrimaryPdf(uri: Uri) {
        scope.launch {
            _state.update { it.copy(isLoading = true, statusMessage = "Opening blueprint...") }
            try {
                val displayName = resolveDisplayName(uri) ?: "Blueprint.pdf"
                val cacheFile = copyUriToCache(uri, "primary_blueprint.pdf")
                primaryCacheFile = cacheFile
                activeRenderFile = cacheFile

                val count = pdfEngine.openPrimary(cacheFile)
                val rendered = pdfEngine.renderPrimaryPage(0)
                val embedded = PdfSaverEngine.loadEmbeddedProject(cacheFile)
                val layers = pdfEngine.readPdfLayers(cacheFile)
                val texts = pdfEngine.extractPageTextBlocks(cacheFile, 0)

                undoStack.clear()
                redoStack.clear()

                _state.update {
                    it.copy(
                        fileName = displayName,
                        pageIndex = 0,
                        pageCount = count,
                        pageWidthPt = rendered?.pageWidthPt ?: 612f,
                        pageHeightPt = rendered?.pageHeightPt ?: 792f,
                        pageBitmap = rendered?.bitmap,
                        highResTile = null,
                        thumbnails = emptyMap(),
                        isLoading = false,
                        detectedTexts = texts,
                        pdfLayers = layers,
                        docScale = embedded?.docScale ?: MeasurementEngine.DEFAULT_SCALE,
                        regions = embedded?.regions ?: emptyList(),
                        annotations = embedded?.annotations ?: emptyList(),
                        selectedAnnotationId = null,
                        inProgressPoints = emptyList(),
                        isDrawingCutout = false,
                        pendingAreaOuter = emptyList(),
                        pendingAreaHoles = emptyList(),
                        overlay = OverlayCompareState(),
                        canUndo = false,
                        canRedo = false,
                        statusMessage = "Loaded $displayName • ${texts.size} editable text blocks detected"
                    )
                }
                loadThumbnailsAsync(count)
            } catch (e: Exception) {
                _state.update { it.copy(isLoading = false, statusMessage = "Failed to open PDF: ${e.message}") }
            }
        }
    }

    private fun loadThumbnailsAsync(pageCount: Int) {
        scope.launch {
            val maxThumbs = min(pageCount, 30)
            for (i in 0 until maxThumbs) {
                val bmp = pdfEngine.renderThumbnail(i) ?: continue
                _state.update { s -> s.copy(thumbnails = s.thumbnails + (i to bmp)) }
            }
        }
    }

    /**
     * Zero-Blur Dynamic Viewport Tile Render: triggered smoothly whenever user zooms/pans.
     */
    fun requestHighResTile(
        pdfLeft: Float,
        pdfTop: Float,
        pdfRight: Float,
        pdfBottom: Float,
        viewportW: Int,
        viewportH: Int,
        zoom: Float
    ) {
        if (_state.value.overlay.enabled || _state.value.pageBitmap == null) return
        val pageIdx = _state.value.pageIndex
        tileJob?.cancel()
        tileJob = scope.launch {
            val tile = pdfEngine.renderViewportTile(
                pageIndex = pageIdx,
                pdfLeft = pdfLeft,
                pdfTop = pdfTop,
                pdfRight = pdfRight,
                pdfBottom = pdfBottom,
                targetW = viewportW,
                targetH = viewportH,
                zoomKey = zoom
            )
            if (tile != null && _state.value.pageIndex == pageIdx) {
                _state.update { it.copy(highResTile = tile) }
            }
        }
    }

    fun updateZoomPercent(percent: Int) {
        _state.update { it.copy(zoomPercent = percent.coerceIn(10, 5000)) }
    }

    fun triggerZoomAction(factor: Float?) {
        // factor == null means Fit Page
        _state.update { it.copy(requestedZoomFactor = factor, zoomTrigger = it.zoomTrigger + 1) }
    }

    fun toggleLeftPanel(tab: LeftPanelTab) {
        _state.update { s ->
            s.copy(leftPanel = if (s.leftPanel == tab) LeftPanelTab.NONE else tab)
        }
    }

    fun togglePdfLayer(layerName: String) {
        val src = primaryCacheFile ?: return
        val updated = _state.value.pdfLayers.map {
            if (it.name == layerName) it.copy(enabled = !it.enabled) else it
        }
        scope.launch {
            _state.update { it.copy(isLoading = true, pdfLayers = updated) }
            val layeredFile = File(appContext.cacheDir, "layered_blueprint.pdf")
            val ok = pdfEngine.applyPdfLayers(src, layeredFile, updated)
            if (ok) {
                activeRenderFile = layeredFile
                pdfEngine.openPrimary(layeredFile)
                val rendered = pdfEngine.renderPrimaryPage(_state.value.pageIndex)
                _state.update {
                    it.copy(
                        pageBitmap = rendered?.bitmap ?: it.pageBitmap,
                        highResTile = null,
                        isLoading = false,
                        statusMessage = "Layer '$layerName' updated"
                    )
                }
            } else {
                _state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun applyToolChestPreset(preset: ToolChestPreset) {
        _state.update {
            it.copy(
                activeTool = preset.toolMode,
                activeColorHex = preset.colorHex,
                activeStampTitle = if (preset.toolMode == ToolMode.STAMP) preset.tag.ifBlank { preset.name } else it.activeStampTitle,
                countGroupName = if (preset.toolMode == ToolMode.MEASURE_COUNT && preset.tag.isNotBlank()) preset.tag else it.countGroupName,
                leftPanel = LeftPanelTab.NONE,
                inProgressPoints = emptyList(),
                isDrawingCutout = false,
                statusMessage = "Tool Chest: ${preset.name}"
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun focusDetectedText(item: DetectedPdfText) {
        _state.update {
            it.copy(
                highlightedTextId = item.id,
                leftPanel = LeftPanelTab.NONE,
                activeTool = ToolMode.EDIT_PDF_TEXT,
                statusMessage = "Found '${item.text}' — tap to edit"
            )
        }
    }

    fun openComparePdf(uri: Uri) {
        scope.launch {
            val baseBmp = _state.value.pageBitmap ?: return@launch
            _state.update {
                it.copy(
                    overlay = it.overlay.copy(isComputing = true),
                    statusMessage = "Computing Red/Blue Revision Overlay..."
                )
            }
            try {
                val rev2Name = resolveDisplayName(uri) ?: "Revision2.pdf"
                val cacheFile = copyUriToCache(uri, "compare_rev2.pdf")
                compareCacheFile = cacheFile
                pdfEngine.openCompare(cacheFile)
                val rev2Page = pdfEngine.renderComparePage(_state.value.pageIndex)
                rev2PageBitmap = rev2Page?.bitmap
                if (rev2PageBitmap != null) {
                    val diff = pdfEngine.buildOverlayCompareBitmap(baseBmp, rev2PageBitmap!!, 0, 0)
                    _state.update {
                        it.copy(
                            overlay = OverlayCompareState(true, rev2Name, 0, 0, diff, false),
                            statusMessage = "Overlay active: Red = Old, Blue = New ($rev2Name)"
                        )
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(overlay = it.overlay.copy(isComputing = false), statusMessage = "Compare failed: ${e.message}")
                }
            }
        }
    }

    fun nudgeOverlay(dx: Int, dy: Int) {
        val baseBmp = _state.value.pageBitmap ?: return
        val rev2 = rev2PageBitmap ?: return
        val newX = _state.value.overlay.offsetX + dx
        val newY = _state.value.overlay.offsetY + dy
        scope.launch {
            _state.update { it.copy(overlay = it.overlay.copy(offsetX = newX, offsetY = newY, isComputing = true)) }
            val diff = pdfEngine.buildOverlayCompareBitmap(baseBmp, rev2, newX, newY)
            _state.update { it.copy(overlay = it.overlay.copy(diffBitmap = diff, isComputing = false)) }
        }
    }

    fun toggleOverlayEnabled() = _state.update { it.copy(overlay = it.overlay.copy(enabled = !it.overlay.enabled)) }

    fun clearOverlay() {
        scope.launch {
            pdfEngine.closeCompare()
            rev2PageBitmap = null
            _state.update { it.copy(overlay = OverlayCompareState(), statusMessage = "Overlay closed") }
        }
    }

    fun goToPage(targetPage: Int) {
        val count = _state.value.pageCount
        if (count <= 0) return
        val clamped = targetPage.coerceIn(0, count - 1)
        if (clamped == _state.value.pageIndex) return

        scope.launch {
            _state.update { it.copy(isLoading = true) }
            val rendered = pdfEngine.renderPrimaryPage(clamped)
            val texts = primaryCacheFile?.let { pdfEngine.extractPageTextBlocks(it, clamped) } ?: emptyList()
            var updatedOverlay = _state.value.overlay
            if (updatedOverlay.enabled && rendered != null && compareCacheFile != null) {
                val rev2Page = pdfEngine.renderComparePage(clamped)
                rev2PageBitmap = rev2Page?.bitmap
                if (rev2PageBitmap != null) {
                    val diff = pdfEngine.buildOverlayCompareBitmap(rendered.bitmap, rev2PageBitmap!!, updatedOverlay.offsetX, updatedOverlay.offsetY)
                    updatedOverlay = updatedOverlay.copy(diffBitmap = diff)
                }
            }
            _state.update {
                it.copy(
                    pageIndex = clamped,
                    pageWidthPt = rendered?.pageWidthPt ?: it.pageWidthPt,
                    pageHeightPt = rendered?.pageHeightPt ?: it.pageHeightPt,
                    pageBitmap = rendered?.bitmap ?: it.pageBitmap,
                    highResTile = null,
                    detectedTexts = texts,
                    overlay = updatedOverlay,
                    inProgressPoints = emptyList(),
                    isDrawingCutout = false,
                    pendingAreaOuter = emptyList(),
                    pendingAreaHoles = emptyList(),
                    selectedAnnotationId = null,
                    leftPanel = LeftPanelTab.NONE,
                    isLoading = false
                )
            }
        }
    }

    fun selectTool(tool: ToolMode) {
        _state.update {
            it.copy(
                activeTool = tool,
                inProgressPoints = emptyList(),
                isDrawingCutout = false,
                pendingAreaOuter = emptyList(),
                pendingAreaHoles = emptyList(),
                selectedAnnotationId = if (tool == ToolMode.PAN_SELECT) it.selectedAnnotationId else null,
                leftPanel = LeftPanelTab.NONE
            )
        }
    }

    fun setActiveColor(hex: Long) = _state.update { it.copy(activeColorHex = hex) }
    fun setDynamicFillThreshold(v: Int) = _state.update { it.copy(dynamicFillThreshold = v.coerceIn(100, 235)) }
    fun setDynamicFillGapBridge(v: Int) = _state.update { it.copy(dynamicFillGapBridge = v.coerceIn(0, 4)) }
    fun toggleOrtho() = _state.update { it.copy(orthoEnabled = !it.orthoEnabled) }
    fun toggleSnap() = _state.update { it.copy(snapEnabled = !it.snapEnabled) }
    fun toggleAreaRectMode() = _state.update { it.copy(areaRectMode = !it.areaRectMode, inProgressPoints = emptyList(), isDrawingCutout = false) }
    fun setShowScaleDialog(show: Boolean) = _state.update { it.copy(showScaleDialog = show) }
    fun setShowMarkupsSheet(show: Boolean) = _state.update { it.copy(showMarkupsSheet = show) }

    fun applyDocumentScale(scale: ScaleConfig) {
        val current = _state.value
        val updatedAnns = MeasurementEngine.recalculateAll(current.annotations, scale, current.regions)
        _state.update {
            it.copy(
                docScale = scale,
                annotations = updatedAnns,
                showScaleDialog = false,
                pendingCalibration = null,
                statusMessage = "Scale calibrated: ${scale.label}"
            )
        }
    }

    fun confirmCalibration(rawInput: String, unit: MeasureUnit, feetInchesFraction: Boolean) {
        val cal = _state.value.pendingCalibration ?: return
        val realValue = MeasurementEngine.parseDistanceInput(rawInput, unit) ?: return
        if (realValue <= 0.0 || cal.pixelDistancePt <= 0.0) return
        val ppu = cal.pixelDistancePt / realValue
        val newScale = ScaleConfig(
            pointsPerUnit = ppu,
            unit = unit,
            label = "Calibrated (${if (unit == MeasureUnit.FT && feetInchesFraction) "ft-in" else unit.symbol})",
            feetInchesFraction = feetInchesFraction,
            isCalibrated = true
        )
        applyDocumentScale(newScale)
        selectTool(ToolMode.MEASURE_LENGTH)
    }

    fun dismissCalibration() = _state.update { it.copy(pendingCalibration = null, inProgressPoints = emptyList()) }

    fun confirmViewportScale(name: String, scale: ScaleConfig) {
        val vp = _state.value.pendingViewport ?: return
        val x = min(vp.p1.x, vp.p2.x)
        val y = min(vp.p1.y, vp.p2.y)
        val w = abs(vp.p2.x - vp.p1.x)
        val h = abs(vp.p2.y - vp.p1.y)
        if (w < 8f || h < 8f) {
            _state.update { it.copy(pendingViewport = null) }
            return
        }
        val region = ScaleRegion(page = _state.value.pageIndex, x = x, y = y, width = w, height = h, scale = scale, name = name.ifBlank { "Viewport" })
        val newRegions = _state.value.regions + region
        val updatedAnns = MeasurementEngine.recalculateAll(_state.value.annotations, _state.value.docScale, newRegions)
        _state.update {
            it.copy(
                regions = newRegions,
                annotations = updatedAnns,
                pendingViewport = null,
                statusMessage = "Viewport '${region.name}' (${scale.label}) created"
            )
        }
        selectTool(ToolMode.MEASURE_LENGTH)
    }

    fun dismissViewport() = _state.update { it.copy(pendingViewport = null, inProgressPoints = emptyList()) }

    fun confirmCallout(text: String) {
        val pending = _state.value.pendingCallout ?: return
        if (text.isNotBlank()) {
            addAnnotation(
                BlueprintAnnotation.CalloutNote(
                    page = _state.value.pageIndex,
                    colorHex = _state.value.activeColorHex,
                    anchor = pending.anchor,
                    boxPos = pending.boxPos,
                    text = text.trim()
                )
            )
        }
        _state.update { it.copy(pendingCallout = null, inProgressPoints = emptyList()) }
    }

    fun dismissCallout() = _state.update { it.copy(pendingCallout = null, inProgressPoints = emptyList()) }

    fun confirmRichText(text: String, style: RichTextStyle) {
        val pending = _state.value.pendingTextEditor ?: return
        if (text.isNotBlank()) {
            if (pending.existingAnnotationId != null) {
                updateAnnotation(pending.existingAnnotationId) { ann ->
                    if (ann is BlueprintAnnotation.TextMarkup) {
                        ann.copy(text = text, style = style, colorHex = style.colorHex, subject = text.take(24))
                    } else ann
                }
            } else {
                addAnnotation(
                    BlueprintAnnotation.TextMarkup(
                        page = _state.value.pageIndex,
                        subject = text.take(24),
                        colorHex = style.colorHex,
                        position = pending.position,
                        maskRect = pending.maskRect,
                        text = text,
                        style = style
                    )
                )
            }
        }
        _state.update { it.copy(pendingTextEditor = null, selectedAnnotationId = null) }
    }

    fun dismissRichText() = _state.update { it.copy(pendingTextEditor = null) }

    fun confirmVolumeDepth(rawDepth: String) {
        val pending = _state.value.pendingVolumeDepth ?: return
        val unit = _state.value.docScale.unit
        val depth = MeasurementEngine.parseDistanceInput(rawDepth, unit) ?: return
        if (depth <= 0.0) return
        val ann = MeasurementEngine.computeAreaAnnotation(
            page = _state.value.pageIndex,
            outerPoints = pending.outerPoints,
            holes = pending.holes,
            docScale = _state.value.docScale,
            regions = _state.value.regions,
            colorHex = _state.value.activeColorHex,
            depthValue = depth,
            subject = "Volume"
        )
        addAnnotation(ann)
        _state.update { it.copy(pendingVolumeDepth = null, statusMessage = "Volume calculated: ${ann.formattedText}") }
    }

    fun dismissVolumeDepth() = _state.update { it.copy(pendingVolumeDepth = null) }

    fun attachSitePhotoFromUri(uri: Uri, caption: String = "Site Photo") {
        val pending = _state.value.pendingPhotoPin ?: return
        scope.launch {
            try {
                val imgFile = File(appContext.filesDir, "photo_${UUID.randomUUID()}.jpg")
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        imgFile.outputStream().use { out -> input.copyTo(out) }
                    }
                }
                addAnnotation(
                    BlueprintAnnotation.PhotoCapturePin(
                        page = _state.value.pageIndex,
                        colorHex = _state.value.activeColorHex,
                        point = pending.point,
                        imagePath = imgFile.absolutePath,
                        caption = caption
                    )
                )
                _state.update { it.copy(pendingPhotoPin = null, statusMessage = "Site photo pinned to blueprint!") }
            } catch (e: Exception) {
                _state.update { it.copy(pendingPhotoPin = null, statusMessage = "Photo attach failed: ${e.message}") }
            }
        }
    }

    fun dismissPhotoViewer() = _state.update { it.copy(viewingPhotoPin = null) }

    fun onPointPlaced(point: PdfPoint, closeLoopTriggered: Boolean = false) {
        val s = _state.value
        when (s.activeTool) {
            ToolMode.PAN_SELECT -> handleSelectTap(point)

            ToolMode.EDIT_PDF_TEXT -> handleEditPdfTextTap(point)

            ToolMode.TEXT_BOX -> {
                _state.update {
                    it.copy(
                        pendingTextEditor = PendingTextEditor(
                            position = point,
                            maskRect = null,
                            initialText = "",
                            initialStyle = RichTextStyle(
                                colorHex = s.activeColorHex,
                                bgColorHex = 0xFFFFFFFF,
                                transparentBg = false,
                                showBorder = true,
                                fontSizePt = 12f
                            )
                        )
                    )
                }
            }

            ToolMode.CALIBRATE -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    val dist = MeasurementEngine.distancePt(pts[0], pts[1])
                    if (dist > 2.0) {
                        _state.update { it.copy(inProgressPoints = emptyList(), pendingCalibration = PendingCalibration(pts[0], pts[1], dist)) }
                    }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.SCALE_REGION -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    _state.update { it.copy(inProgressPoints = emptyList(), pendingViewport = PendingViewport(pts[0], pts[1])) }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.MEASURE_LENGTH -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    val ann = MeasurementEngine.computeDirectLength(
                        page = s.pageIndex,
                        p1 = pts[0],
                        p2 = pts[1],
                        docScale = s.docScale,
                        regions = s.regions,
                        colorHex = s.activeColorHex
                    )
                    addAnnotation(ann)
                    _state.update { it.copy(inProgressPoints = emptyList()) }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.MEASURE_DIMENSION -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 3) {
                    val ann = MeasurementEngine.computeOffsetDimension(
                        s.pageIndex, pts[0], pts[1], pts[2], s.docScale, s.regions, s.activeColorHex
                    )
                    addAnnotation(ann)
                    _state.update { it.copy(inProgressPoints = emptyList()) }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.DYNAMIC_FILL -> runDynamicFill(point)

            ToolMode.MEASURE_AREA, ToolMode.MEASURE_VOLUME -> {
                val isVol = s.activeTool == ToolMode.MEASURE_VOLUME
                if (s.areaRectMode && !s.isDrawingCutout) {
                    val pts = s.inProgressPoints + point
                    if (pts.size >= 2) {
                        val a = pts[0]; val b = pts[1]
                        val rect = listOf(PdfPoint(a.x, a.y), PdfPoint(b.x, a.y), PdfPoint(b.x, b.y), PdfPoint(a.x, b.y))
                        if (isVol) {
                            _state.update { it.copy(inProgressPoints = emptyList(), pendingVolumeDepth = PendingVolumeDepth(rect, emptyList())) }
                        } else {
                            addAnnotation(MeasurementEngine.computeAreaAnnotation(s.pageIndex, rect, emptyList(), s.docScale, s.regions, s.activeColorHex))
                            _state.update { it.copy(inProgressPoints = emptyList()) }
                        }
                    } else {
                        _state.update { it.copy(inProgressPoints = pts) }
                    }
                } else {
                    if (closeLoopTriggered && s.inProgressPoints.size >= 3) {
                        if (s.isDrawingCutout) {
                            _state.update {
                                it.copy(
                                    pendingAreaHoles = it.pendingAreaHoles + listOf(it.inProgressPoints),
                                    inProgressPoints = emptyList(),
                                    statusMessage = "Cutout added — draw another hole or tap Done"
                                )
                            }
                        } else {
                            finishCurrentDrawing()
                        }
                    } else {
                        _state.update { it.copy(inProgressPoints = it.inProgressPoints + point) }
                    }
                }
            }

            ToolMode.MEASURE_PERIMETER -> _state.update { it.copy(inProgressPoints = it.inProgressPoints + point) }

            ToolMode.MEASURE_ANGLE -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 3) {
                    addAnnotation(MeasurementEngine.computeAngleAnnotation(s.pageIndex, pts[0], pts[1], pts[2], s.activeColorHex))
                    _state.update { it.copy(inProgressPoints = emptyList()) }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.MEASURE_COUNT -> {
                val existingInGroup = s.annotations
                    .filterIsInstance<BlueprintAnnotation.CountPin>()
                    .count { it.groupName.equals(s.countGroupName, ignoreCase = true) }
                addAnnotation(
                    BlueprintAnnotation.CountPin(
                        page = s.pageIndex,
                        subject = s.countGroupName,
                        colorHex = s.activeColorHex,
                        point = point,
                        groupName = s.countGroupName,
                        indexNumber = existingInGroup + 1
                    )
                )
            }

            ToolMode.VISUAL_SEARCH -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    val rect = PdfRect(
                        min(pts[0].x, pts[1].x), min(pts[0].y, pts[1].y),
                        max(pts[0].x, pts[1].x), max(pts[0].y, pts[1].y)
                    )
                    _state.update { it.copy(inProgressPoints = emptyList()) }
                    runVisualSearch(rect)
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.MARKUP_CLOUD -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    addAnnotation(BlueprintAnnotation.RevCloud(page = s.pageIndex, colorHex = s.activeColorHex, p1 = pts[0], p2 = pts[1]))
                    _state.update { it.copy(inProgressPoints = emptyList()) }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.MARKUP_CALLOUT -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    _state.update { it.copy(inProgressPoints = emptyList(), pendingCallout = PendingCallout(pts[0], pts[1])) }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.STAMP -> {
                val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
                addAnnotation(
                    BlueprintAnnotation.StampMarkup(
                        page = s.pageIndex,
                        subject = "Stamp: ${s.activeStampTitle}",
                        colorHex = s.activeColorHex,
                        center = point,
                        stampTitle = s.activeStampTitle,
                        subtitle = "BlueForge • $dateStr"
                    )
                )
            }

            ToolMode.PHOTO_PIN -> {
                _state.update { it.copy(pendingPhotoPin = PendingPhotoPin(point)) }
            }

            ToolMode.MARKUP_PEN, ToolMode.MARKUP_HIGHLIGHT -> Unit
        }
    }

    private fun handleEditPdfTextTap(point: PdfPoint) {
        val s = _state.value
        // 1. Check if tapping an already-edited TextMarkup first
        val existingText = s.annotations
            .filterIsInstance<BlueprintAnnotation.TextMarkup>()
            .filter { it.page == s.pageIndex }
            .lastOrNull { ann ->
                ann.maskRect?.contains(point, 10f) == true || MeasurementEngine.distancePt(ann.position, point) < 30.0
            }
        if (existingText != null) {
            _state.update {
                it.copy(
                    pendingTextEditor = PendingTextEditor(
                        existingAnnotationId = existingText.id,
                        position = existingText.position,
                        maskRect = existingText.maskRect,
                        initialText = existingText.text,
                        initialStyle = existingText.style
                    )
                )
            }
            return
        }

        // 2. Check extracted PDF text blocks
        val hitBlock = s.detectedTexts.firstOrNull { it.rect.contains(point, 8f) }
        if (hitBlock != null) {
            _state.update {
                it.copy(
                    pendingTextEditor = PendingTextEditor(
                        position = PdfPoint(hitBlock.rect.left, hitBlock.rect.top),
                        maskRect = hitBlock.rect,
                        initialText = hitBlock.text,
                        initialStyle = RichTextStyle(
                            fontSizePt = hitBlock.fontSizePt.coerceIn(7f, 48f),
                            colorHex = 0xFF0F172A,
                            bgColorHex = 0xFFFFFFFF,
                            transparentBg = false,
                            showBorder = false
                        )
                    )
                )
            }
        } else {
            // 3. Fallback for scanned/vector-outlined text: create clean white-masked replacement box right at tap
            val autoMask = PdfRect(point.x - 4f, point.y - 2f, point.x + 76f, point.y + 18f)
            _state.update {
                it.copy(
                    pendingTextEditor = PendingTextEditor(
                        position = point,
                        maskRect = autoMask,
                        initialText = "",
                        initialStyle = RichTextStyle(
                            fontSizePt = 12f,
                            colorHex = 0xFF0F172A,
                            bgColorHex = 0xFFFFFFFF,
                            transparentBg = false,
                            showBorder = false
                        )
                    ),
                    statusMessage = "Vector/scanned text: whiteout replacement box ready"
                )
            }
        }
    }

    private fun handleSelectTap(point: PdfPoint) {
        val pageAnns = _state.value.annotations.filter { it.page == _state.value.pageIndex }
        val hit = pageAnns.lastOrNull { ann ->
            when (ann) {
                is BlueprintAnnotation.PhotoCapturePin -> MeasurementEngine.distancePt(ann.point, point) < 28.0
                is BlueprintAnnotation.TextMarkup -> ann.maskRect?.contains(point, 10f) == true || MeasurementEngine.distancePt(ann.position, point) < 32.0
                is BlueprintAnnotation.DistanceDim -> listOf(ann.p1, ann.p2, ann.dimStart, ann.dimEnd).any { MeasurementEngine.distancePt(it, point) < 26.0 }
                is BlueprintAnnotation.AreaMeasure -> (ann.points + listOf(MeasurementEngine.centroid(ann.points))).any { MeasurementEngine.distancePt(it, point) < 28.0 }
                is BlueprintAnnotation.PerimeterMeasure -> ann.points.any { MeasurementEngine.distancePt(it, point) < 26.0 }
                is BlueprintAnnotation.AngleMeasure -> listOf(ann.leg1, ann.vertex, ann.leg2).any { MeasurementEngine.distancePt(it, point) < 26.0 }
                is BlueprintAnnotation.CountPin -> MeasurementEngine.distancePt(ann.point, point) < 24.0
                is BlueprintAnnotation.RevCloud -> listOf(ann.p1, ann.p2, PdfPoint((ann.p1.x + ann.p2.x) / 2f, (ann.p1.y + ann.p2.y) / 2f)).any { MeasurementEngine.distancePt(it, point) < 28.0 }
                is BlueprintAnnotation.CalloutNote -> listOf(ann.anchor, ann.boxPos).any { MeasurementEngine.distancePt(it, point) < 28.0 }
                is BlueprintAnnotation.StampMarkup -> MeasurementEngine.distancePt(ann.center, point) < 42.0
                is BlueprintAnnotation.HighlightPath -> ann.points.any { MeasurementEngine.distancePt(it, point) < 24.0 }
                is BlueprintAnnotation.FreehandPath -> ann.points.any { MeasurementEngine.distancePt(it, point) < 24.0 }
            }
        }
        when (hit) {
            is BlueprintAnnotation.PhotoCapturePin -> _state.update { it.copy(viewingPhotoPin = hit, selectedAnnotationId = null) }
            is BlueprintAnnotation.TextMarkup -> _state.update {
                it.copy(
                    pendingTextEditor = PendingTextEditor(hit.id, hit.position, hit.maskRect, hit.text, hit.style),
                    selectedAnnotationId = hit.id
                )
            }
            else -> _state.update { it.copy(selectedAnnotationId = hit?.id) }
        }
    }

    private fun runDynamicFill(seedPoint: PdfPoint) {
        val bmp = _state.value.pageBitmap ?: return
        val s = _state.value
        scope.launch {
            _state.update { it.copy(isLoading = true, statusMessage = "Dynamic Fill scanning walls...") }
            val poly = SmartCadEngine.computeDynamicFillPolygon(
                bitmap = bmp,
                seedPdf = seedPoint,
                pageWidthPt = s.pageWidthPt,
                pageHeightPt = s.pageHeightPt,
                inkThreshold = s.dynamicFillThreshold,
                gapBridgePx = s.dynamicFillGapBridge
            )
            if (poly != null && poly.size >= 3) {
                val ann = MeasurementEngine.computeAreaAnnotation(
                    page = s.pageIndex,
                    outerPoints = poly,
                    holes = emptyList(),
                    docScale = s.docScale,
                    regions = s.regions,
                    colorHex = s.activeColorHex,
                    subject = "Dynamic Fill Room"
                )
                addAnnotation(ann)
                _state.update { it.copy(isLoading = false, statusMessage = "Room filled: ${ann.formattedText}") }
            } else {
                _state.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Room not enclosed — increase Gap Bridge in Measure panel or use Area tool"
                    )
                }
            }
        }
    }

    private fun runVisualSearch(rect: PdfRect) {
        val bmp = _state.value.pageBitmap ?: return
        val s = _state.value
        if (rect.width < 5f || rect.height < 5f) return
        scope.launch {
            _state.update { it.copy(isLoading = true, statusMessage = "VisualSearch scanning sheet for symbols...") }
            val matches = SmartCadEngine.findVisualMatches(bmp, rect, s.pageWidthPt, s.pageHeightPt)
            if (matches.isNotEmpty()) {
                val grp = "VisualMatch"
                val baseCount = s.annotations.filterIsInstance<BlueprintAnnotation.CountPin>().count { it.groupName == grp }
                val newPins = matches.mapIndexed { idx, pt ->
                    BlueprintAnnotation.CountPin(
                        page = s.pageIndex,
                        subject = grp,
                        colorHex = s.activeColorHex,
                        point = pt,
                        groupName = grp,
                        indexNumber = baseCount + idx + 1
                    )
                }
                val current = _state.value.annotations
                undoStack.addLast(current)
                redoStack.clear()
                _state.update {
                    it.copy(
                        annotations = current + newPins,
                        canUndo = undoStack.isNotEmpty(),
                        canRedo = false,
                        isLoading = false,
                        statusMessage = "VisualSearch found & pinned ${newPins.size} matching symbols!"
                    )
                }
            } else {
                _state.update { it.copy(isLoading = false, statusMessage = "No matching symbols found — draw a tighter box") }
            }
        }
    }

    fun commitFreehandStroke(points: List<PdfPoint>, isHighlight: Boolean) {
        if (points.size < 2) return
        if (isHighlight) {
            addAnnotation(
                BlueprintAnnotation.HighlightPath(
                    page = _state.value.pageIndex,
                    colorHex = if (_state.value.activeColorHex == 0xFF0F172A) 0xFFFACC15 else _state.value.activeColorHex,
                    points = points
                )
            )
        } else {
            addAnnotation(
                BlueprintAnnotation.FreehandPath(
                    page = _state.value.pageIndex,
                    colorHex = _state.value.activeColorHex,
                    points = points
                )
            )
        }
    }

    fun startCutoutPhase() {
        val s = _state.value
        if (s.activeTool != ToolMode.MEASURE_AREA && s.activeTool != ToolMode.MEASURE_VOLUME) return
        if (!s.isDrawingCutout && s.inProgressPoints.size >= 3) {
            _state.update {
                it.copy(
                    pendingAreaOuter = it.inProgressPoints,
                    pendingAreaHoles = emptyList(),
                    inProgressPoints = emptyList(),
                    isDrawingCutout = true,
                    statusMessage = "Cutout Mode: tap hole corners, then Done"
                )
            }
        } else if (s.isDrawingCutout && s.inProgressPoints.size >= 3) {
            _state.update {
                it.copy(
                    pendingAreaHoles = it.pendingAreaHoles + listOf(it.inProgressPoints),
                    inProgressPoints = emptyList(),
                    statusMessage = "Cutout #${it.pendingAreaHoles.size + 1} added"
                )
            }
        }
    }

    fun finishCurrentDrawing() {
        val s = _state.value
        when (s.activeTool) {
            ToolMode.MEASURE_AREA, ToolMode.MEASURE_VOLUME -> {
                val outer = if (s.isDrawingCutout) s.pendingAreaOuter else s.inProgressPoints
                val holes = if (s.isDrawingCutout) {
                    if (s.inProgressPoints.size >= 3) s.pendingAreaHoles + listOf(s.inProgressPoints) else s.pendingAreaHoles
                } else emptyList()
                if (outer.size >= 3) {
                    if (s.activeTool == ToolMode.MEASURE_VOLUME) {
                        _state.update {
                            it.copy(
                                pendingVolumeDepth = PendingVolumeDepth(outer, holes),
                                inProgressPoints = emptyList(), isDrawingCutout = false,
                                pendingAreaOuter = emptyList(), pendingAreaHoles = emptyList()
                            )
                        }
                        return
                    } else {
                        addAnnotation(MeasurementEngine.computeAreaAnnotation(s.pageIndex, outer, holes, s.docScale, s.regions, s.activeColorHex))
                    }
                }
                cancelCurrentDrawing()
            }
            ToolMode.MEASURE_PERIMETER -> {
                if (s.inProgressPoints.size >= 2) {
                    addAnnotation(MeasurementEngine.computePerimeterAnnotation(s.pageIndex, s.inProgressPoints, s.docScale, s.regions, s.activeColorHex))
                }
                cancelCurrentDrawing()
            }
            ToolMode.MEASURE_DIMENSION -> {
                if (s.inProgressPoints.size == 2) {
                    addAnnotation(MeasurementEngine.computeDirectLength(s.pageIndex, s.inProgressPoints[0], s.inProgressPoints[1], s.docScale, s.regions, s.activeColorHex))
                }
                cancelCurrentDrawing()
            }
            else -> cancelCurrentDrawing()
        }
    }

    fun undoLastPoint() = _state.update { s -> if (s.inProgressPoints.isNotEmpty()) s.copy(inProgressPoints = s.inProgressPoints.dropLast(1)) else s }

    fun cancelCurrentDrawing() {
        _state.update { it.copy(inProgressPoints = emptyList(), isDrawingCutout = false, pendingAreaOuter = emptyList(), pendingAreaHoles = emptyList()) }
    }

    fun nudgeSelectedText(dx: Float, dy: Float) {
        val id = _state.value.selectedAnnotationId ?: return
        updateAnnotation(id) { ann ->
            if (ann is BlueprintAnnotation.TextMarkup) {
                ann.copy(position = PdfPoint(ann.position.x + dx, ann.position.y + dy))
            } else ann
        }
    }

    private fun addAnnotation(ann: BlueprintAnnotation) {
        val current = _state.value.annotations
        undoStack.addLast(current)
        if (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        _state.update { it.copy(annotations = current + ann, canUndo = undoStack.isNotEmpty(), canRedo = false) }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeLast()
        redoStack.addLast(_state.value.annotations)
        _state.update { it.copy(annotations = prev, selectedAnnotationId = null, canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty()) }
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        undoStack.addLast(_state.value.annotations)
        _state.update { it.copy(annotations = next, selectedAnnotationId = null, canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty()) }
    }

    fun clearSelection() = _state.update { it.copy(selectedAnnotationId = null) }

    fun cycleAnnotationStatus(id: String) {
        updateAnnotation(id) { ann ->
            when (ann) {
                is BlueprintAnnotation.DistanceDim -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.AreaMeasure -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.PerimeterMeasure -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.AngleMeasure -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.CountPin -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.RevCloud -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.CalloutNote -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.TextMarkup -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.StampMarkup -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.HighlightPath -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.FreehandPath -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.PhotoCapturePin -> ann.copy(status = ann.status.next())
            }
        }
    }

    fun updateAnnotationSubject(id: String, newSubject: String) {
        if (newSubject.isBlank()) return
        updateAnnotation(id) { ann ->
            when (ann) {
                is BlueprintAnnotation.DistanceDim -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.AreaMeasure -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.PerimeterMeasure -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.AngleMeasure -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.CountPin -> ann.copy(subject = newSubject, groupName = newSubject)
                is BlueprintAnnotation.RevCloud -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.CalloutNote -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.TextMarkup -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.StampMarkup -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.HighlightPath -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.FreehandPath -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.PhotoCapturePin -> ann.copy(subject = newSubject, caption = newSubject)
            }
        }
    }

    fun deleteAnnotation(id: String) {
        val current = _state.value.annotations
        if (current.none { it.id == id }) return
        undoStack.addLast(current)
        redoStack.clear()
        _state.update {
            it.copy(
                annotations = current.filterNot { a -> a.id == id },
                selectedAnnotationId = null,
                pendingTextEditor = null,
                viewingPhotoPin = null,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false
            )
        }
    }

    private fun updateAnnotation(id: String, transform: (BlueprintAnnotation) -> BlueprintAnnotation) {
        val current = _state.value.annotations
        undoStack.addLast(current)
        redoStack.clear()
        _state.update {
            it.copy(
                annotations = current.map { a -> if (a.id == id) transform(a) else a },
                canUndo = undoStack.isNotEmpty(),
                canRedo = false
            )
        }
    }

    fun saveAnnotatedPdfToUri(destUri: Uri) {
        val src = activeRenderFile ?: primaryCacheFile ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, statusMessage = "Saving PDF with Rich Text & ISO /Measure...") }
            try {
                appContext.contentResolver.openOutputStream(destUri)?.use { out ->
                    PdfSaverEngine.saveAnnotatedPdf(src, out, _state.value.docScale, _state.value.regions, _state.value.annotations)
                }
                _state.update { it.copy(isLoading = false, statusMessage = "PDF saved! Compatible with Bluebeam Revu Desktop.") }
            } catch (e: Exception) {
                _state.update { it.copy(isLoading = false, statusMessage = "Save failed: ${e.message}") }
            }
        }
    }

    fun exportTakeoffCsvToUri(destUri: Uri) {
        scope.launch {
            try {
                val csv = ExportEngine.buildTakeoffCsv(_state.value.fileName ?: "Blueprint.pdf", _state.value.docScale, _state.value.annotations)
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(destUri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
                }
                _state.update { it.copy(statusMessage = "Takeoff CSV exported!") }
            } catch (e: Exception) {
                _state.update { it.copy(statusMessage = "CSV export failed: ${e.message}") }
            }
        }
    }

    fun exportTakeoffXlsxToUri(destUri: Uri) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(destUri)?.use { out ->
                        ExportEngine.writeTakeoffXlsx(out, _state.value.fileName ?: "Blueprint.pdf", _state.value.docScale, _state.value.annotations)
                    }
                }
                _state.update { it.copy(statusMessage = "Excel .xlsx Takeoff (with live formulas) exported!") }
            } catch (e: Exception) {
                _state.update { it.copy(statusMessage = "Excel export failed: ${e.message}") }
            }
        }
    }

    fun clearStatusMessage() = _state.update { it.copy(statusMessage = null) }

    private suspend fun copyUriToCache(uri: Uri, targetName: String): File = withContext(Dispatchers.IO) {
        val outFile = File(appContext.cacheDir, targetName)
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            outFile.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Cannot read selected file")
        outFile
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()

    fun dispose() {
        tileJob?.cancel()
        scope.launch { pdfEngine.closeAll() }
        scope.cancel()
    }
}
