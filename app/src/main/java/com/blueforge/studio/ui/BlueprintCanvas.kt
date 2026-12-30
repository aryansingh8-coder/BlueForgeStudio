package com.blueforge.studio.ui

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.blueforge.studio.engine.MeasurementEngine
import com.blueforge.studio.engine.SnapEngine
import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.PdfPoint
import com.blueforge.studio.model.ScaleRegion
import com.blueforge.studio.model.SnapKind
import com.blueforge.studio.model.SnapResult
import com.blueforge.studio.model.ToolMode
import com.blueforge.studio.viewmodel.StudioUiState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun BlueprintCanvas(
    state: StudioUiState,
    onPointPlaced: (PdfPoint, Boolean) -> Unit,
    onFreehandCommitted: (List<PdfPoint>) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBitmap = if (state.overlay.enabled && state.overlay.diffBitmap != null) {
        state.overlay.diffBitmap
    } else {
        state.pageBitmap
    }

    val imageBitmap = remember(activeBitmap) { activeBitmap?.asImageBitmap() }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    // Active drag point (for precision placement + 3x Loupe)
    var liveTouchPdfPt by remember { mutableStateOf<PdfPoint?>(null) }
    var liveSnap by remember { mutableStateOf<SnapResult?>(null) }
    var liveFreehand by remember { mutableStateOf<List<PdfPoint>>(emptyList()) }

    // Fit page nicely whenever a new page or file loads
    LaunchedEffect(state.fileName, state.pageIndex, canvasSize) {
        if (canvasSize.width > 0 && canvasSize.height > 0 && state.pageWidthPt > 0f) {
            val fitX = (canvasSize.width * 0.94f) / state.pageWidthPt
            val fitY = (canvasSize.height * 0.90f) / state.pageHeightPt
            val fit = min(fitX, fitY).coerceIn(0.2f, 6f)
            zoom = fit
            panOffset = Offset(
                (canvasSize.width - state.pageWidthPt * fit) / 2f,
                (canvasSize.height - state.pageHeightPt * fit) / 2f
            )
        }
    }

    fun screenToPdf(screen: Offset): PdfPoint {
        return PdfPoint(
            ((screen.x - panOffset.x) / zoom).coerceIn(0f, state.pageWidthPt),
            ((screen.y - panOffset.y) / zoom).coerceIn(0f, state.pageHeightPt)
        )
    }

    fun pdfToScreen(pt: PdfPoint): Offset {
        return Offset(pt.x * zoom + panOffset.x, pt.y * zoom + panOffset.y)
    }

    val pageAnnotations = remember(state.annotations, state.pageIndex) {
        state.annotations.filter { it.page == state.pageIndex }
    }
    val pageRegions = remember(state.regions, state.pageIndex) {
        state.regions.filter { it.page == state.pageIndex }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ForgeColors.DeepNavy)
            .onSizeChanged { canvasSize = it }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(
                    state.activeTool,
                    state.snapEnabled,
                    state.orthoEnabled,
                    state.areaRectMode,
                    state.isDrawingCutout,
                    state.inProgressPoints,
                    pageAnnotations,
                    state.pageWidthPt,
                    state.pageHeightPt
                ) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        var isMultiTouch = false
                        var movedDistance = 0f
                        var lastPos = firstDown.position

                        if (state.activeTool == ToolMode.MARKUP_PEN) {
                            liveFreehand = listOf(screenToPdf(firstDown.position))
                        } else if (state.activeTool != ToolMode.PAN_SELECT) {
                            val raw = screenToPdf(firstDown.position)
                            val snap = resolveToolPoint(raw, state, pageAnnotations, zoom)
                            liveTouchPdfPt = snap.point
                            liveSnap = snap
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount == 0) break

                            if (pressedCount >= 2) {
                                // 2-finger pinch-zoom & pan works seamlessly in EVERY tool!
                                isMultiTouch = true
                                liveTouchPdfPt = null
                                liveSnap = null
                                liveFreehand = emptyList()

                                val z = event.calculateZoom()
                                val pan = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                val oldZoom = zoom
                                val newZoom = (oldZoom * z).coerceIn(0.2f, 18f)
                                val ratio = newZoom / oldZoom
                                panOffset = Offset(
                                    centroid.x - (centroid.x - panOffset.x) * ratio + pan.x,
                                    centroid.y - (centroid.y - panOffset.y) * ratio + pan.y
                                )
                                zoom = newZoom
                                event.changes.forEach { it.consume() }
                            } else if (!isMultiTouch) {
                                val change = event.changes.first()
                                val delta = change.position - lastPos
                                movedDistance += hypot(delta.x.toDouble(), delta.y.toDouble()).toFloat()
                                lastPos = change.position

                                when (state.activeTool) {
                                    ToolMode.PAN_SELECT -> {
                                        panOffset += delta
                                        change.consume()
                                    }
                                    ToolMode.MARKUP_PEN -> {
                                        val pt = screenToPdf(change.position)
                                        liveFreehand = liveFreehand + pt
                                        change.consume()
                                    }
                                    else -> {
                                        val raw = screenToPdf(change.position)
                                        val snap = resolveToolPoint(raw, state, pageAnnotations, zoom)
                                        liveTouchPdfPt = snap.point
                                        liveSnap = snap
                                        change.consume()
                                    }
                                }
                            }
                        }

                        // Gesture lifted
                        if (!isMultiTouch) {
                            when (state.activeTool) {
                                ToolMode.PAN_SELECT -> {
                                    if (movedDistance < 14f) {
                                        onPointPlaced(screenToPdf(lastPos), false)
                                    }
                                }
                                ToolMode.MARKUP_PEN -> {
                                    if (liveFreehand.size >= 2) {
                                        onFreehandCommitted(liveFreehand)
                                    }
                                    liveFreehand = emptyList()
                                }
                                else -> {
                                    val finalPt = liveTouchPdfPt ?: screenToPdf(lastPos)
                                    val closeLoop = liveSnap?.kind == SnapKind.CLOSE_LOOP
                                    liveTouchPdfPt = null
                                    liveSnap = null
                                    onPointPlaced(finalPt, closeLoop)
                                }
                            }
                        }
                    }
                }
        ) {
            if (imageBitmap != null) {
                // Draw PDF page
                val dstW = (state.pageWidthPt * zoom).roundToInt().coerceAtLeast(1)
                val dstH = (state.pageHeightPt * zoom).roundToInt().coerceAtLeast(1)
                val dstOffset = IntOffset(panOffset.x.roundToInt(), panOffset.y.roundToInt())

                // Subtle blueprint page shadow
                drawRect(
                    color = Color(0x66000000),
                    topLeft = Offset(panOffset.x + 6f, panOffset.y + 8f),
                    size = Size(dstW.toFloat(), dstH.toFloat())
                )
                drawImage(
                    image = imageBitmap,
                    dstOffset = dstOffset,
                    dstSize = IntSize(dstW, dstH)
                )

                // Draw Scale Viewports (Regions)
                for (region in pageRegions) {
                    drawScaleRegion(region, { pdfToScreen(it) }, zoom)
                }

                // Draw saved annotations
                for (ann in pageAnnotations) {
                    val isSelected = ann.id == state.selectedAnnotationId
                    drawBlueprintAnnotation(ann, isSelected, { pdfToScreen(it) }, zoom, state)
                }

                // Draw in-progress tool preview
                drawInProgressTool(
                    state = state,
                    livePoint = liveTouchPdfPt,
                    liveFreehand = liveFreehand,
                    toScreen = { pdfToScreen(it) },
                    zoom = zoom
                )

                // Draw CAD Snap Reticle
                liveSnap?.let { snap ->
                    if (snap.kind != SnapKind.NONE) {
                        val sPt = pdfToScreen(snap.point)
                        val reticleColor = if (snap.kind == SnapKind.CLOSE_LOOP) ForgeColors.CadGreen else ForgeColors.CadCyan
                        drawRect(
                            color = reticleColor,
                            topLeft = Offset(sPt.x - 10f, sPt.y - 10f),
                            size = Size(20f, 20f),
                            style = Stroke(width = 3f)
                        )
                        drawCircle(color = reticleColor, radius = 3.5f, center = sPt)
                    }
                }
            }
        }

        // ── Floating 3x Precision Magnifier Loupe (keeps fingertip from hiding corners) ──
        val loupePt = liveTouchPdfPt
        if (loupePt != null && imageBitmap != null && state.activeTool != ToolMode.PAN_SELECT && state.activeTool != ToolMode.MARKUP_PEN) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 12.dp)
                    .size(124.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White)
                    .border(2.dp, ForgeColors.CadCyan, RoundedCornerShape(18.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val bmpW = imageBitmap.width.toFloat()
                    val bmpH = imageBitmap.height.toFloat()
                    val pxX = (loupePt.x / state.pageWidthPt) * bmpW
                    val pxY = (loupePt.y / state.pageHeightPt) * bmpH
                    val cropHalf = (min(bmpW, bmpH) / (zoom * 5.2f)).coerceIn(36f, 220f)

                    val srcLeft = (pxX - cropHalf).roundToInt().coerceIn(0, (bmpW - 2).roundToInt())
                    val srcTop = (pxY - cropHalf).roundToInt().coerceIn(0, (bmpH - 2).roundToInt())
                    val srcW = (cropHalf * 2).roundToInt().coerceIn(2, bmpW.roundToInt() - srcLeft)
                    val srcH = (cropHalf * 2).roundToInt().coerceIn(2, bmpH.roundToInt() - srcTop)

                    drawImage(
                        image = imageBitmap,
                        srcOffset = IntOffset(srcLeft, srcTop),
                        srcSize = IntSize(srcW, srcH),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                    )

                    // Precision CAD Crosshair
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    drawLine(Color(0xCC0EA5E9), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1.6f)
                    drawLine(Color(0xCC0EA5E9), Offset(0f, cy), Offset(size.width, cy), strokeWidth = 1.6f)
                    drawCircle(Color(0xFFEF4444), radius = 4f, center = Offset(cx, cy), style = Stroke(2f))
                }
            }
        }
    }
}

private fun resolveToolPoint(
    raw: PdfPoint,
    state: StudioUiState,
    pageAnnotations: List<BlueprintAnnotation>,
    zoom: Float
): SnapResult {
    val snapRadiusPt = (22f / zoom).coerceIn(4f, 36f)
    val allowClose = state.activeTool == ToolMode.MEASURE_AREA && !state.areaRectMode
    val snapped = SnapEngine.findSnap(
        raw = raw,
        pageAnnotations = pageAnnotations,
        inProgressPoints = state.inProgressPoints,
        snapRadiusPt = snapRadiusPt,
        enableSnap = state.snapEnabled,
        allowCloseLoop = allowClose
    )
    if (snapped.kind != SnapKind.NONE) return snapped

    // Ortho 45°/90° lock relative to previous point
    if (state.orthoEnabled && state.inProgressPoints.isNotEmpty()) {
        val last = state.inProgressPoints.last()
        return SnapResult(SnapEngine.applyOrtho(last, raw, 45.0), SnapKind.NONE)
    }
    return SnapResult(raw, SnapKind.NONE)
}

private fun DrawScope.drawScaleRegion(
    region: ScaleRegion,
    toScreen: (PdfPoint) -> Offset,
    zoom: Float
) {
    val tl = toScreen(PdfPoint(region.x, region.y))
    val br = toScreen(PdfPoint(region.x + region.width, region.y + region.height))
    val w = br.x - tl.x
    val h = br.y - tl.y
    drawRect(
        color = Color(0x1438BDF8),
        topLeft = tl,
        size = Size(w, h)
    )
    drawRect(
        color = ForgeColors.CadCyan,
        topLeft = tl,
        size = Size(w, h),
        style = Stroke(width = 2.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
    )
    drawPillLabel("${region.name}: ${region.scale.label}", Offset(tl.x + 8f, tl.y - 8f), 0xFF0284C7)
}

private fun DrawScope.drawBlueprintAnnotation(
    ann: BlueprintAnnotation,
    selected: Boolean,
    toScreen: (PdfPoint) -> Offset,
    zoom: Float,
    state: StudioUiState
) {
    val baseColor = Color(ann.colorHex).copy(alpha = ann.opacity)
    val strokePx = (ann.strokeWidth * zoom).coerceIn(2f, 10f) + if (selected) 2f else 0f

    when (ann) {
        is BlueprintAnnotation.DistanceDim -> {
            drawDimensionShape(
                p1 = toScreen(ann.p1),
                p2 = toScreen(ann.p2),
                dimStart = toScreen(ann.dimStart),
                dimEnd = toScreen(ann.dimEnd),
                label = ann.formattedText,
                color = baseColor,
                colorHex = ann.colorHex,
                strokePx = strokePx
            )
        }

        is BlueprintAnnotation.AreaMeasure -> {
            drawAreaPolygon(
                outer = ann.points.map(toScreen),
                holes = ann.holes.map { h -> h.map(toScreen) },
                label = ann.formattedText,
                subject = if (ann.subject != "Area") ann.subject else null,
                color = baseColor,
                colorHex = ann.colorHex,
                strokePx = strokePx,
                hatch = ann.hatchEnabled
            )
            // Optional edge-length labels
            if (ann.showEdgeLengths && ann.points.size >= 3) {
                val scale = MeasurementEngine.resolveScaleAt(
                    ann.page,
                    MeasurementEngine.centroid(ann.points),
                    state.docScale,
                    state.regions
                )
                for (i in ann.points.indices) {
                    val a = ann.points[i]
                    val b = ann.points[(i + 1) % ann.points.size]
                    val sa = toScreen(a)
                    val sb = toScreen(b)
                    if (hypot((sb.x - sa.x).toDouble(), (sb.y - sa.y).toDouble()) > 68.0) {
                        val len = MeasurementEngine.distancePt(a, b) / scale.pointsPerUnit
                        val txt = MeasurementEngine.formatLength(len, scale.unit, scale.feetInchesFraction)
                        drawRotatedText(txt, sa, sb, ann.colorHex, textSizePx = 22f)
                    }
                }
            }
        }

        is BlueprintAnnotation.PerimeterMeasure -> {
            val sPts = ann.points.map(toScreen)
            if (sPts.size >= 2) {
                val p = Path().apply {
                    moveTo(sPts[0].x, sPts[0].y)
                    for (i in 1 until sPts.size) lineTo(sPts[i].x, sPts[i].y)
                }
                drawPath(p, color = baseColor, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
                sPts.forEach { drawCircle(baseColor, radius = 5f, center = it) }
                drawPillLabel(ann.formattedText, sPts.last() + Offset(10f, -12f), ann.colorHex)
            }
        }

        is BlueprintAnnotation.CountPin -> {
            val c = toScreen(ann.point)
            val rad = (11f * zoom).coerceIn(13f, 24f)
            drawCircle(Color.White, radius = rad + 2.5f, center = c)
            drawCircle(baseColor, radius = rad, center = c)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = rad * 1.05f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            drawContext.canvas.nativeCanvas.drawText(
                ann.indexNumber.toString(),
                c.x,
                c.y + paint.textSize * 0.35f,
                paint
            )
        }

        is BlueprintAnnotation.RevCloud -> {
            val a = toScreen(ann.p1)
            val b = toScreen(ann.p2)
            drawScallopedCloud(a, b, baseColor, strokePx)
        }

        is BlueprintAnnotation.CalloutNote -> {
            val anchor = toScreen(ann.anchor)
            val box = toScreen(ann.boxPos)
            drawLine(baseColor, anchor, box, strokeWidth = strokePx, cap = StrokeCap.Round)
            drawArrowHead(box, anchor, baseColor, 14f)
            drawPillLabel(ann.text, box, ann.colorHex)
        }

        is BlueprintAnnotation.FreehandPath -> {
            val sPts = ann.points.map(toScreen)
            if (sPts.size >= 2) {
                val path = Path().apply {
                    moveTo(sPts[0].x, sPts[0].y)
                    for (i in 1 until sPts.size) lineTo(sPts[i].x, sPts[i].y)
                }
                drawPath(path, color = baseColor, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

private fun DrawScope.drawInProgressTool(
    state: StudioUiState,
    livePoint: PdfPoint?,
    liveFreehand: List<PdfPoint>,
    toScreen: (PdfPoint) -> Offset,
    zoom: Float
) {
    val color = Color(state.activeColorHex)
    val pts = state.inProgressPoints

    if (state.activeTool == ToolMode.MARKUP_PEN && liveFreehand.size >= 2) {
        val sPts = liveFreehand.map(toScreen)
        val path = Path().apply {
            moveTo(sPts[0].x, sPts[0].y)
            for (i in 1 until sPts.size) lineTo(sPts[i].x, sPts[i].y)
        }
        drawPath(path, color = color, style = Stroke(3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        return
    }

    val previewPts = if (livePoint != null) pts + livePoint else pts

    when (state.activeTool) {
        ToolMode.CALIBRATE -> {
            if (previewPts.size >= 2) {
                val a = toScreen(previewPts[0])
                val b = toScreen(previewPts[1])
                drawLine(ForgeColors.CadCyan, a, b, strokeWidth = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)))
                drawCircle(ForgeColors.CadCyan, 7f, a)
                drawCircle(ForgeColors.CadCyan, 7f, b)
                drawPillLabel("Reference Length", Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f - 16f), 0xFF0284C7)
            } else if (previewPts.size == 1) {
                drawCircle(ForgeColors.CadCyan, 8f, toScreen(previewPts[0]))
            }
        }

        ToolMode.SCALE_REGION -> {
            if (previewPts.size >= 2) {
                val a = toScreen(previewPts[0])
                val b = toScreen(previewPts[1])
                val tl = Offset(min(a.x, b.x), min(a.y, b.y))
                val sz = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y))
                drawRect(Color(0x2238BDF8), tl, sz)
                drawRect(ForgeColors.CadCyan, tl, sz, style = Stroke(2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
            }
        }

        ToolMode.MEASURE_DISTANCE -> {
            if (previewPts.size == 2) {
                val p1 = previewPts[0]
                val p2 = previewPts[1]
                val mid = PdfPoint((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
                val sc = MeasurementEngine.resolveScaleAt(state.pageIndex, mid, state.docScale, state.regions)
                val txt = MeasurementEngine.formatLength(MeasurementEngine.distancePt(p1, p2) / sc.pointsPerUnit, sc.unit, sc.feetInchesFraction)
                drawDimensionShape(toScreen(p1), toScreen(p2), toScreen(p1), toScreen(p2), txt, color, state.activeColorHex, 3f)
            } else if (previewPts.size >= 3) {
                val preview = MeasurementEngine.computeDistanceAnnotation(
                    state.pageIndex, previewPts[0], previewPts[1], previewPts[2],
                    state.docScale, state.regions, state.activeColorHex
                )
                drawDimensionShape(
                    toScreen(preview.p1), toScreen(preview.p2),
                    toScreen(preview.dimStart), toScreen(preview.dimEnd),
                    preview.formattedText, color, state.activeColorHex, 3f
                )
            } else if (previewPts.size == 1) {
                drawCircle(color, 7f, toScreen(previewPts[0]))
            }
        }

        ToolMode.MEASURE_AREA -> {
            if (state.areaRectMode && !state.isDrawingCutout && previewPts.size >= 2) {
                val a = previewPts[0]
                val b = previewPts[1]
                val rect = listOf(PdfPoint(a.x, a.y), PdfPoint(b.x, a.y), PdfPoint(b.x, b.y), PdfPoint(a.x, b.y))
                val preview = MeasurementEngine.computeAreaAnnotation(state.pageIndex, rect, emptyList(), state.docScale, state.regions, state.activeColorHex)
                drawAreaPolygon(rect.map(toScreen), emptyList(), preview.formattedText, null, color, state.activeColorHex, 3f, true)
            } else if (state.isDrawingCutout) {
                val holes = if (previewPts.size >= 3) state.pendingAreaHoles + listOf(previewPts) else state.pendingAreaHoles
                val preview = MeasurementEngine.computeAreaAnnotation(state.pageIndex, state.pendingAreaOuter, holes, state.docScale, state.regions, state.activeColorHex)
                drawAreaPolygon(
                    state.pendingAreaOuter.map(toScreen),
                    holes.map { h -> h.map(toScreen) },
                    preview.formattedText,
                    "Cutout Mode",
                    color,
                    state.activeColorHex,
                    3f,
                    true
                )
                if (previewPts.size in 1..2) {
                    previewPts.forEach { drawCircle(ForgeColors.CadCyan, 6f, toScreen(it)) }
                }
            } else if (previewPts.size >= 3) {
                val preview = MeasurementEngine.computeAreaAnnotation(state.pageIndex, previewPts, emptyList(), state.docScale, state.regions, state.activeColorHex)
                drawAreaPolygon(previewPts.map(toScreen), emptyList(), preview.formattedText, null, color, state.activeColorHex, 3f, true)
            } else if (previewPts.size == 2) {
                drawLine(color, toScreen(previewPts[0]), toScreen(previewPts[1]), strokeWidth = 3f)
                previewPts.forEach { drawCircle(color, 6f, toScreen(it)) }
            } else if (previewPts.size == 1) {
                drawCircle(color, 7f, toScreen(previewPts[0]))
            }
        }

        ToolMode.MEASURE_PERIMETER -> {
            if (previewPts.size >= 2) {
                val sPts = previewPts.map(toScreen)
                val p = Path().apply {
                    moveTo(sPts[0].x, sPts[0].y)
                    for (i in 1 until sPts.size) lineTo(sPts[i].x, sPts[i].y)
                }
                drawPath(p, color = color, style = Stroke(3.2f, cap = StrokeCap.Round))
                val preview = MeasurementEngine.computePerimeterAnnotation(state.pageIndex, previewPts, state.docScale, state.regions, state.activeColorHex)
                drawPillLabel(preview.formattedText, sPts.last() + Offset(12f, -14f), state.activeColorHex)
            } else if (previewPts.size == 1) {
                drawCircle(color, 7f, toScreen(previewPts[0]))
            }
        }

        ToolMode.MARKUP_CLOUD -> {
            if (previewPts.size >= 2) {
                drawScallopedCloud(toScreen(previewPts[0]), toScreen(previewPts[1]), color, 3f)
            } else if (previewPts.size == 1) {
                drawCircle(color, 7f, toScreen(previewPts[0]))
            }
        }

        ToolMode.MARKUP_CALLOUT -> {
            if (previewPts.size >= 2) {
                val a = toScreen(previewPts[0])
                val b = toScreen(previewPts[1])
                drawLine(color, a, b, strokeWidth = 3f)
                drawArrowHead(b, a, color, 14f)
            } else if (previewPts.size == 1) {
                drawCircle(color, 7f, toScreen(previewPts[0]))
            }
        }

        else -> Unit
    }
}

private fun DrawScope.drawDimensionShape(
    p1: Offset,
    p2: Offset,
    dimStart: Offset,
    dimEnd: Offset,
    label: String,
    color: Color,
    colorHex: Long,
    strokePx: Float
) {
    // Extension lines
    drawLine(color.copy(alpha = 0.75f), p1, dimStart, strokeWidth = strokePx * 0.75f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
    drawLine(color.copy(alpha = 0.75f), p2, dimEnd, strokeWidth = strokePx * 0.75f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))

    // Main dimension line
    drawLine(color, dimStart, dimEnd, strokeWidth = strokePx, cap = StrokeCap.Round)

    // Architectural open-circle + slash endings
    drawCircle(Color.White, radius = 5.5f, center = dimStart)
    drawCircle(color, radius = 5.5f, center = dimStart, style = Stroke(2.2f))
    drawCircle(Color.White, radius = 5.5f, center = dimEnd)
    drawCircle(color, radius = 5.5f, center = dimEnd, style = Stroke(2.2f))

    drawRotatedText(label, dimStart, dimEnd, colorHex, textSizePx = 28f)
}

private fun DrawScope.drawAreaPolygon(
    outer: List<Offset>,
    holes: List<List<Offset>>,
    label: String,
    subject: String?,
    color: Color,
    colorHex: Long,
    strokePx: Float,
    hatch: Boolean
) {
    if (outer.size < 3) return
    val outerPdf = outer.map { PdfPoint(it.x, it.y) }
    val holesPdf = holes.map { h -> h.map { PdfPoint(it.x, it.y) } }
    val (orientedOuter, orientedHoles) = MeasurementEngine.orientRingsForNonZeroFill(outerPdf, holesPdf)

    val combined = Path().apply {
        fillType = PathFillType.NonZero
        moveTo(orientedOuter[0].x, orientedOuter[0].y)
        for (i in 1 until orientedOuter.size) lineTo(orientedOuter[i].x, orientedOuter[i].y)
        close()
        for (hole in orientedHoles) {
            moveTo(hole[0].x, hole[0].y)
            for (i in 1 until hole.size) lineTo(hole[i].x, hole[i].y)
            close()
        }
    }

    drawPath(combined, color = color.copy(alpha = 0.16f))

    // 45° architectural diagonal hatch clipped cleanly to outer minus cutouts
    if (hatch) {
        val minX = outer.minOf { it.x }
        val maxX = outer.maxOf { it.x }
        val minY = outer.minOf { it.y }
        val maxY = outer.maxOf { it.y }
        val spacing = 18f
        clipPath(combined) {
            var x = minX - (maxY - minY)
            while (x < maxX + (maxY - minY)) {
                drawLine(
                    color = color.copy(alpha = 0.25f),
                    start = Offset(x, minY),
                    end = Offset(x + (maxY - minY), maxY),
                    strokeWidth = 1.4f
                )
                x += spacing
            }
        }
    }

    // Crisp borders
    drawPath(combined, color = color, style = Stroke(width = strokePx, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))

    // Centroid pill label
    val cx = outer.map { it.x }.average().toFloat()
    val cy = outer.map { it.y }.average().toFloat()
    val fullText = if (subject != null) "$subject: $label" else label
    drawPillLabel(fullText, Offset(cx, cy), colorHex)
}

private fun DrawScope.drawScallopedCloud(p1: Offset, p2: Offset, color: Color, strokePx: Float) {
    val left = min(p1.x, p2.x)
    val right = max(p1.x, p2.x)
    val top = min(p1.y, p2.y)
    val bottom = max(p1.y, p2.y)
    if (right - left < 8f || bottom - top < 8f) return

    val corners = listOf(
        Offset(left, top),
        Offset(right, top),
        Offset(right, bottom),
        Offset(left, bottom)
    )
    val path = Path()
    val step = 28f
    for (i in corners.indices) {
        val a = corners[i]
        val b = corners[(i + 1) % corners.size]
        val len = hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat()
        val count = max(2, (len / step).roundToInt())
        val dx = (b.x - a.x) / count
        val dy = (b.y - a.y) / count
        val segLen = max(1f, hypot(dx.toDouble(), dy.toDouble()).toFloat())
        val nx = dy / segLen * (step * 0.45f)
        val ny = -dx / segLen * (step * 0.45f)
        for (k in 0 until count) {
            val sx = a.x + dx * k
            val sy = a.y + dy * k
            val ex = a.x + dx * (k + 1)
            val ey = a.y + dy * (k + 1)
            val mx = (sx + ex) / 2f + nx
            val my = (sy + ey) / 2f + ny
            if (i == 0 && k == 0) path.moveTo(sx, sy)
            path.quadraticBezierTo(mx, my, ex, ey)
        }
    }
    drawPath(path, color = color.copy(alpha = 0.08f))
    drawPath(path, color = color, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawArrowHead(from: Offset, to: Offset, color: Color, sizePx: Float) {
    val angle = atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())
    val a1 = angle + PI * 0.85
    val a2 = angle - PI * 0.85
    val path = Path().apply {
        moveTo(to.x, to.y)
        lineTo((to.x + sizePx * cos(a1)).toFloat(), (to.y + sizePx * sin(a1)).toFloat())
        lineTo((to.x + sizePx * cos(a2)).toFloat(), (to.y + sizePx * sin(a2)).toFloat())
        close()
    }
    drawPath(path, color = color)
}

private fun DrawScope.drawRotatedText(
    text: String,
    a: Offset,
    b: Offset,
    colorHex: Long,
    textSizePx: Float
) {
    val midX = (a.x + b.x) / 2f
    val midY = (a.y + b.y) / 2f
    val deg = MeasurementEngine.readableAngleDeg(b.x - a.x, b.y - a.y)
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorHex.toInt()
        textSize = textSizePx
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(225, 255, 255, 255)
    }
    val w = textPaint.measureText(text)
    val nc = drawContext.canvas.nativeCanvas
    nc.save()
    nc.translate(midX, midY)
    nc.rotate(deg)
    nc.drawRoundRect(RectF(-w / 2f - 8f, -textSizePx - 8f, w / 2f + 8f, -4f), 8f, 8f, bgPaint)
    nc.drawText(text, 0f, -10f, textPaint)
    nc.restore()
}

private fun DrawScope.drawPillLabel(text: String, center: Offset, accentHex: Long) {
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentHex.toInt()
        textSize = 26f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(235, 255, 255, 255)
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentHex.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    val w = textPaint.measureText(text)
    val rect = RectF(center.x - w / 2f - 12f, center.y - 20f, center.x + w / 2f + 12f, center.y + 12f)
    val nc = drawContext.canvas.nativeCanvas
    nc.drawRoundRect(rect, 10f, 10f, bgPaint)
    nc.drawRoundRect(rect, 10f, 10f, borderPaint)
    nc.drawText(text, center.x, center.y + 4f, textPaint)
}
