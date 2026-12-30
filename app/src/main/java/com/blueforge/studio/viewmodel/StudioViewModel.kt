package com.blueforge.studio.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.blueforge.studio.engine.ExportEngine
import com.blueforge.studio.engine.MeasurementEngine
import com.blueforge.studio.engine.PdfBlueprintEngine
import com.blueforge.studio.engine.PdfSaverEngine
import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.MarkupStatus
import com.blueforge.studio.model.MeasureUnit
import com.blueforge.studio.model.OverlayCompareState
import com.blueforge.studio.model.PdfPoint
import com.blueforge.studio.model.PendingCalibration
import com.blueforge.studio.model.PendingCallout
import com.blueforge.studio.model.PendingViewport
import com.blueforge.studio.model.ScaleConfig
import com.blueforge.studio.model.ScaleRegion
import com.blueforge.studio.model.ToolMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.min

data class StudioUiState(
    val fileName: String? = null,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val pageWidthPt: Float = 612f,
    val pageHeightPt: Float = 792f,
    val pageBitmap: Bitmap? = null,
    val rotationDeg: Int = 0,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,

    val activeTool: ToolMode = ToolMode.PAN_SELECT,
    val activeColorHex: Long = 0xFFEF4444,
    val orthoEnabled: Boolean = false,
    val snapEnabled: Boolean = true,
    val areaRectMode: Boolean = false,
    val countGroupName: String = "Fixture",

    val docScale: ScaleConfig = MeasurementEngine.DEFAULT_SCALE,
    val regions: List<ScaleRegion> = emptyList(),
    val annotations: List<BlueprintAnnotation> = emptyList(),
    val selectedAnnotationId: String? = null,

    // Multi-step drawing buffers
    val inProgressPoints: List<PdfPoint> = emptyList(),
    val isDrawingCutout: Boolean = false,
    val pendingAreaOuter: List<PdfPoint> = emptyList(),
    val pendingAreaHoles: List<List<PdfPoint>> = emptyList(),

    // Dialog triggers
    val pendingCalibration: PendingCalibration? = null,
    val pendingViewport: PendingViewport? = null,
    val pendingCallout: PendingCallout? = null,
    val showScaleDialog: Boolean = false,
    val showMarkupsSheet: Boolean = false,

    // Red/Blue Overlay Compare
    val overlay: OverlayCompareState = OverlayCompareState(),

    val canUndo: Boolean = false,
    val canRedo: Boolean = false
)

class StudioViewModel(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val pdfEngine = PdfBlueprintEngine()

    private val _state = MutableStateFlow(StudioUiState())
    val state: StateFlow<StudioUiState> = _state.asStateFlow()

    private var primaryCacheFile: File? = null
    private var compareCacheFile: File? = null
    private var rev2PageBitmap: Bitmap? = null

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

                val count = pdfEngine.openPrimary(cacheFile)
                val rendered = pdfEngine.renderPrimaryPage(0)
                val embedded = PdfSaverEngine.loadEmbeddedProject(cacheFile)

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
                        rotationDeg = 0,
                        isLoading = false,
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
                        statusMessage = if (embedded != null) {
                            "Loaded $displayName (${embedded.annotations.size} markups restored)"
                        } else {
                            "Loaded $displayName ($count pages)"
                        }
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isLoading = false, statusMessage = "Failed to open PDF: ${e.message}")
                }
            }
        }
    }

    fun openComparePdf(uri: Uri) {
        scope.launch {
            val baseBmp = _state.value.pageBitmap ?: return@launch
            _state.update {
                it.copy(
                    overlay = it.overlay.copy(isComputing = true),
                    statusMessage = "Generating Red/Blue Revision Overlay..."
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
                            overlay = OverlayCompareState(
                                enabled = true,
                                rev2FileName = rev2Name,
                                offsetX = 0,
                                offsetY = 0,
                                overlayOpacity = 0.9f,
                                diffBitmap = diff,
                                isComputing = false
                            ),
                            statusMessage = "Overlay active: Red = Old, Blue = New ($rev2Name)"
                        )
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        overlay = it.overlay.copy(isComputing = false),
                        statusMessage = "Compare failed: ${e.message}"
                    )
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

    fun toggleOverlayEnabled() {
        _state.update { it.copy(overlay = it.overlay.copy(enabled = !it.overlay.enabled)) }
    }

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
            var updatedOverlay = _state.value.overlay
            if (updatedOverlay.enabled && rendered != null && compareCacheFile != null) {
                val rev2Page = pdfEngine.renderComparePage(clamped)
                rev2PageBitmap = rev2Page?.bitmap
                if (rev2PageBitmap != null) {
                    val diff = pdfEngine.buildOverlayCompareBitmap(
                        rendered.bitmap,
                        rev2PageBitmap!!,
                        updatedOverlay.offsetX,
                        updatedOverlay.offsetY
                    )
                    updatedOverlay = updatedOverlay.copy(diffBitmap = diff)
                }
            }
            _state.update {
                it.copy(
                    pageIndex = clamped,
                    pageWidthPt = rendered?.pageWidthPt ?: it.pageWidthPt,
                    pageHeightPt = rendered?.pageHeightPt ?: it.pageHeightPt,
                    pageBitmap = rendered?.bitmap ?: it.pageBitmap,
                    overlay = updatedOverlay,
                    inProgressPoints = emptyList(),
                    isDrawingCutout = false,
                    pendingAreaOuter = emptyList(),
                    pendingAreaHoles = emptyList(),
                    selectedAnnotationId = null,
                    isLoading = false
                )
            }
        }
    }

    fun rotatePage90() {
        _state.update { it.copy(rotationDeg = (it.rotationDeg + 90) % 360) }
    }

    fun selectTool(tool: ToolMode) {
        _state.update {
            it.copy(
                activeTool = tool,
                inProgressPoints = emptyList(),
                isDrawingCutout = false,
                pendingAreaOuter = emptyList(),
                pendingAreaHoles = emptyList(),
                selectedAnnotationId = if (tool == ToolMode.PAN_SELECT) it.selectedAnnotationId else null
            )
        }
    }

    fun setActiveColor(hex: Long) {
        _state.update { it.copy(activeColorHex = hex) }
    }

    fun toggleOrtho() = _state.update { it.copy(orthoEnabled = !it.orthoEnabled) }
    fun toggleSnap() = _state.update { it.copy(snapEnabled = !it.snapEnabled) }
    fun toggleAreaRectMode() = _state.update {
        it.copy(
            areaRectMode = !it.areaRectMode,
            inProgressPoints = emptyList(),
            isDrawingCutout = false
        )
    }

    fun setCountGroupName(name: String) {
        _state.update { it.copy(countGroupName = name.ifBlank { "Fixture" }) }
    }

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
                statusMessage = "Scale set to ${scale.label} — measurements updated"
            )
        }
    }

    fun confirmCalibration(realValue: Double, unit: MeasureUnit, feetInchesFraction: Boolean) {
        val cal = _state.value.pendingCalibration ?: return
        if (realValue <= 0.0 || cal.pixelDistancePt <= 0.0) return
        val ppu = cal.pixelDistancePt / realValue
        val newScale = ScaleConfig(
            pointsPerUnit = ppu,
            unit = unit,
            label = "Calibrated (${unit.symbol})",
            feetInchesFraction = feetInchesFraction
        )
        applyDocumentScale(newScale)
        selectTool(ToolMode.MEASURE_DISTANCE)
    }

    fun dismissCalibration() {
        _state.update { it.copy(pendingCalibration = null, inProgressPoints = emptyList()) }
    }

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
        val region = ScaleRegion(
            page = _state.value.pageIndex,
            x = x,
            y = y,
            width = w,
            height = h,
            scale = scale,
            name = name.ifBlank { "Viewport" }
        )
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
        selectTool(ToolMode.MEASURE_DISTANCE)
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

    /**
     * Primary tap/drop handler for CAD tools (coordinates in PDF points).
     */
    fun onPointPlaced(point: PdfPoint, closeLoopTriggered: Boolean = false) {
        val s = _state.value
        when (s.activeTool) {
            ToolMode.PAN_SELECT -> selectAnnotationNear(point)

            ToolMode.CALIBRATE -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    val dist = MeasurementEngine.distancePt(pts[0], pts[1])
                    if (dist > 2.0) {
                        _state.update {
                            it.copy(
                                inProgressPoints = emptyList(),
                                pendingCalibration = PendingCalibration(pts[0], pts[1], dist)
                            )
                        }
                    }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.SCALE_REGION -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    _state.update {
                        it.copy(
                            inProgressPoints = emptyList(),
                            pendingViewport = PendingViewport(pts[0], pts[1])
                        )
                    }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.MEASURE_DISTANCE -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 3) {
                    val ann = MeasurementEngine.computeDistanceAnnotation(
                        page = s.pageIndex,
                        p1 = pts[0],
                        p2 = pts[1],
                        offsetClick = pts[2],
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

            ToolMode.MEASURE_AREA -> {
                if (s.areaRectMode && !s.isDrawingCutout) {
                    val pts = s.inProgressPoints + point
                    if (pts.size >= 2) {
                        val a = pts[0]
                        val b = pts[1]
                        val rect = listOf(
                            PdfPoint(a.x, a.y),
                            PdfPoint(b.x, a.y),
                            PdfPoint(b.x, b.y),
                            PdfPoint(a.x, b.y)
                        )
                        val ann = MeasurementEngine.computeAreaAnnotation(
                            page = s.pageIndex,
                            outerPoints = rect,
                            holes = emptyList(),
                            docScale = s.docScale,
                            regions = s.regions,
                            colorHex = s.activeColorHex
                        )
                        addAnnotation(ann)
                        _state.update { it.copy(inProgressPoints = emptyList()) }
                    } else {
                        _state.update { it.copy(inProgressPoints = pts) }
                    }
                } else {
                    if (closeLoopTriggered && s.inProgressPoints.size >= 3) {
                        if (s.isDrawingCutout) {
                            // Commit current cutout hole, stay ready for more holes or Done
                            _state.update {
                                it.copy(
                                    pendingAreaHoles = it.pendingAreaHoles + listOf(it.inProgressPoints),
                                    inProgressPoints = emptyList(),
                                    statusMessage = "Cutout added — draw another hole or tap Done"
                                )
                            }
                        } else {
                            // Close outer boundary and enter cutout-ready state
                            finishAreaOrEnterCutout(enterCutout = false)
                        }
                    } else {
                        _state.update { it.copy(inProgressPoints = it.inProgressPoints + point) }
                    }
                }
            }

            ToolMode.MEASURE_PERIMETER -> {
                _state.update { it.copy(inProgressPoints = it.inProgressPoints + point) }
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

            ToolMode.MARKUP_CLOUD -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    addAnnotation(
                        BlueprintAnnotation.RevCloud(
                            page = s.pageIndex,
                            colorHex = s.activeColorHex,
                            p1 = pts[0],
                            p2 = pts[1]
                        )
                    )
                    _state.update { it.copy(inProgressPoints = emptyList()) }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.MARKUP_CALLOUT -> {
                val pts = s.inProgressPoints + point
                if (pts.size >= 2) {
                    _state.update {
                        it.copy(
                            inProgressPoints = emptyList(),
                            pendingCallout = PendingCallout(pts[0], pts[1])
                        )
                    }
                } else {
                    _state.update { it.copy(inProgressPoints = pts) }
                }
            }

            ToolMode.MARKUP_PEN -> Unit // Handled via commitFreehandStroke
        }
    }

    fun commitFreehandStroke(points: List<PdfPoint>) {
        if (points.size < 2) return
        addAnnotation(
            BlueprintAnnotation.FreehandPath(
                page = _state.value.pageIndex,
                colorHex = _state.value.activeColorHex,
                points = points
            )
        )
    }

    fun startCutoutPhase() {
        val s = _state.value
        if (s.activeTool != ToolMode.MEASURE_AREA) return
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
            ToolMode.MEASURE_AREA -> finishAreaOrEnterCutout(enterCutout = false)
            ToolMode.MEASURE_PERIMETER -> {
                if (s.inProgressPoints.size >= 2) {
                    val ann = MeasurementEngine.computePerimeterAnnotation(
                        page = s.pageIndex,
                        points = s.inProgressPoints,
                        docScale = s.docScale,
                        regions = s.regions,
                        colorHex = s.activeColorHex
                    )
                    addAnnotation(ann)
                }
                _state.update { it.copy(inProgressPoints = emptyList()) }
            }
            ToolMode.MEASURE_DISTANCE -> {
                // If user placed 2 points and taps Done, place dimension directly on the line
                if (s.inProgressPoints.size == 2) {
                    val ann = MeasurementEngine.computeDistanceAnnotation(
                        page = s.pageIndex,
                        p1 = s.inProgressPoints[0],
                        p2 = s.inProgressPoints[1],
                        offsetClick = s.inProgressPoints[0],
                        docScale = s.docScale,
                        regions = s.regions,
                        colorHex = s.activeColorHex
                    )
                    addAnnotation(ann)
                }
                _state.update { it.copy(inProgressPoints = emptyList()) }
            }
            else -> cancelCurrentDrawing()
        }
    }

    private fun finishAreaOrEnterCutout(enterCutout: Boolean) {
        val s = _state.value
        val outer = if (s.isDrawingCutout) s.pendingAreaOuter else s.inProgressPoints
        val holes = if (s.isDrawingCutout) {
            if (s.inProgressPoints.size >= 3) s.pendingAreaHoles + listOf(s.inProgressPoints)
            else s.pendingAreaHoles
        } else emptyList()

        if (outer.size >= 3 && !enterCutout) {
            val ann = MeasurementEngine.computeAreaAnnotation(
                page = s.pageIndex,
                outerPoints = outer,
                holes = holes,
                docScale = s.docScale,
                regions = s.regions,
                colorHex = s.activeColorHex
            )
            addAnnotation(ann)
        }
        _state.update {
            it.copy(
                inProgressPoints = emptyList(),
                isDrawingCutout = false,
                pendingAreaOuter = emptyList(),
                pendingAreaHoles = emptyList()
            )
        }
    }

    fun undoLastPoint() {
        _state.update { s ->
            if (s.inProgressPoints.isNotEmpty()) {
                s.copy(inProgressPoints = s.inProgressPoints.dropLast(1))
            } else s
        }
    }

    fun cancelCurrentDrawing() {
        _state.update {
            it.copy(
                inProgressPoints = emptyList(),
                isDrawingCutout = false,
                pendingAreaOuter = emptyList(),
                pendingAreaHoles = emptyList()
            )
        }
    }

    private fun addAnnotation(ann: BlueprintAnnotation) {
        val current = _state.value.annotations
        undoStack.addLast(current)
        if (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        _state.update {
            it.copy(
                annotations = current + ann,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false
            )
        }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeLast()
        redoStack.addLast(_state.value.annotations)
        _state.update {
            it.copy(
                annotations = prev,
                selectedAnnotationId = null,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        undoStack.addLast(_state.value.annotations)
        _state.update {
            it.copy(
                annotations = next,
                selectedAnnotationId = null,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun selectAnnotationNear(pt: PdfPoint) {
        val pageAnns = _state.value.annotations.filter { it.page == _state.value.pageIndex }
        val hit = pageAnns.lastOrNull { ann ->
            val pts = when (ann) {
                is BlueprintAnnotation.DistanceDim -> listOf(ann.p1, ann.p2, ann.dimStart, ann.dimEnd)
                is BlueprintAnnotation.AreaMeasure -> ann.points + listOf(MeasurementEngine.centroid(ann.points))
                is BlueprintAnnotation.PerimeterMeasure -> ann.points
                is BlueprintAnnotation.CountPin -> listOf(ann.point)
                is BlueprintAnnotation.RevCloud -> listOf(ann.p1, ann.p2, PdfPoint((ann.p1.x + ann.p2.x) / 2f, (ann.p1.y + ann.p2.y) / 2f))
                is BlueprintAnnotation.CalloutNote -> listOf(ann.anchor, ann.boxPos)
                is BlueprintAnnotation.FreehandPath -> ann.points
            }
            pts.any { MeasurementEngine.distancePt(it, pt) < 28.0 }
        }
        _state.update { it.copy(selectedAnnotationId = hit?.id) }
    }

    fun clearSelection() = _state.update { it.copy(selectedAnnotationId = null) }

    fun cycleAnnotationStatus(id: String) {
        updateAnnotation(id) { ann ->
            when (ann) {
                is BlueprintAnnotation.DistanceDim -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.AreaMeasure -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.PerimeterMeasure -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.CountPin -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.RevCloud -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.CalloutNote -> ann.copy(status = ann.status.next())
                is BlueprintAnnotation.FreehandPath -> ann.copy(status = ann.status.next())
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
                is BlueprintAnnotation.CountPin -> ann.copy(subject = newSubject, groupName = newSubject)
                is BlueprintAnnotation.RevCloud -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.CalloutNote -> ann.copy(subject = newSubject)
                is BlueprintAnnotation.FreehandPath -> ann.copy(subject = newSubject)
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
        val src = primaryCacheFile ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, statusMessage = "Saving PDF with ISO /Measure data...") }
            try {
                appContext.contentResolver.openOutputStream(destUri)?.use { out ->
                    PdfSaverEngine.saveAnnotatedPdf(
                        sourceFile = src,
                        outputStream = out,
                        docScale = _state.value.docScale,
                        regions = _state.value.regions,
                        annotations = _state.value.annotations
                    )
                }
                _state.update {
                    it.copy(isLoading = false, statusMessage = "Saved! Bluebeam-compatible /Measure PDF exported.")
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isLoading = false, statusMessage = "Save failed: ${e.message}")
                }
            }
        }
    }

    fun exportTakeoffCsvToUri(destUri: Uri) {
        scope.launch {
            try {
                val csv = ExportEngine.buildTakeoffCsv(
                    fileName = _state.value.fileName ?: "Blueprint.pdf",
                    docScale = _state.value.docScale,
                    annotations = _state.value.annotations
                )
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(destUri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                }
                _state.update { it.copy(statusMessage = "Quantity Takeoff CSV exported for Excel/Sheets!") }
            } catch (e: Exception) {
                _state.update { it.copy(statusMessage = "CSV export failed: ${e.message}") }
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

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()
    }

    fun dispose() {
        scope.launch { pdfEngine.closeAll() }
        scope.cancel()
    }
}
