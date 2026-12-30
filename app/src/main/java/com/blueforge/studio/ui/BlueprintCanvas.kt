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
import com.blueforge.studio.engine.SmartCadEngine
import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.PdfPoint
import com.blueforge.studio.model.ScaleRegion
import com.blueforge.studio.model.SnapKind
import com.blueforge.studio.model.SnapResult
import com.blueforge.studio.model.TextAlignMode
import com.blueforge.studio.model.ToolMode
import com.blueforge.studio.viewmodel.StudioUiState
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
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
    onFreehandCommitted: (List<PdfPoint>, Boolean) -> Unit,
    onRequestHighResTile: (Float, Float, Float, Float, Int, Int, Float) -> Unit,
    onZoomPercentChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBitmap = if (state.overlay.enabled && state.overlay.diffBitmap != null) {
        state.overlay.diffBitmap
    } else {
        state.pageBitmap
    }

    val baseImageBitmap = remember(activeBitmap) { activeBitmap?.asImageBitmap() }
    val tileImageBitmap = remember(state.highResTile) { state.highResTile?.bitmap?.asImageBitmap() }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var fitZoom by remember { mutableFloatStateOf(1f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    var liveTouchPdfPt by remember { mutableStateOf<PdfPoint?>(null) }
    var liveSnap by remember { mutableStateOf<SnapResult?>(null) }
    var liveFreehand by remember { mutableStateOf<List<PdfPoint>>(emptyList()) }

    fun fitToScreen() {
        if (canvasSize.width > 0 && canvasSize.height > 0 && state.pageWidthPt > 0f) {
            val fitX = (canvasSize.width * 0.92f) / state.pageWidthPt
            val fitY = (canvasSize.height * 0.86f) / state.pageHeightPt
            val fit = min(fitX, fitY).coerceIn(0.15f, 8f)
            fitZoom = fit
            zoom = fit
            panOffset = Offset(
                (canvasSize.width - state.pageWidthPt * fit) / 2f,
                (canvasSize.height - state.pageHeightPt * fit) / 2f
            )
            onZoomPercentChanged(100)
        }
    }

    LaunchedEffect(state.fileName, state.pageIndex, canvasSize) {
        fitToScreen()
    }

    // Handle Top Bar Zoom +/- / Fit buttons
    LaunchedEffect(state.zoomTrigger) {
        if (state.zoomTrigger == 0 || canvasSize.width == 0) return@LaunchedEffect
        val factor = state.requestedZoomFactor
        if (factor == null) {
            fitToScreen()
        } else {
            val cx = canvasSize.width / 2f
            val cy = canvasSize.height / 2f
            val oldZ = zoom
            val newZ = (oldZ * factor).coerceIn(0.15f, 45f)
            val ratio = newZ / oldZ
            panOffset = Offset(cx - (cx - panOffset.x) * ratio, cy - (cy - panOffset.y) * ratio)
            zoom = newZ
            onZoomPercentChanged(((newZ / fitZoom.coerceAtLeast(0.01f)) * 100f).roundToInt())
        }
    }

    // ── ZERO-BLUR DYNAMIC HIGH-RES TILE TRIGGER (Debounced 110ms) ──
    LaunchedEffect(state.pageIndex, zoom, panOffset, canvasSize, state.overlay.enabled, state.pageBitmap) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0 || state.overlay.enabled || state.pageBitmap == null) return@LaunchedEffect
        delay(110)
        val visLeft = ((-panOffset.x) / zoom).coerceIn(0f, state.pageWidthPt)
        val visTop = ((-panOffset.y) / zoom).coerceIn(0f, state.pageHeightPt)
        val visRight = ((canvasSize.width - panOffset.x) / zoom).coerceIn(0f, state.pageWidthPt)
        val visBottom = ((canvasSize.height - panOffset.y) / zoom).coerceIn(0f, state.pageHeightPt)
        if (visRight - visLeft > 2f && visBottom - visTop > 2f) {
            // Render crisp native vector tile covering visible viewport with 12% margin
            val padX = (visRight - visLeft) * 0.12f
            val padY = (visBottom - visTop) * 0.12f
            onRequestHighResTile(
                (visLeft - padX).coerceAtLeast(0f),
                (visTop - padY).coerceAtLeast(0f),
                (visRight + padX).coerceAtMost(state.pageWidthPt),
                (visBottom + padY).coerceAtMost(state.pageHeightPt),
                canvasSize.width,
                canvasSize.height,
                zoom
            )
        }
    }

    fun screenToPdf(screen: Offset): PdfPoint = PdfPoint(
        ((screen.x - panOffset.x) / zoom).coerceIn(0f, state.pageWidthPt),
        ((screen.y - panOffset.y) / zoom).coerceIn(0f, state.pageHeightPt)
    )

    fun pdfToScreen(pt: PdfPoint): Offset = Offset(pt.x * zoom + panOffset.x, pt.y * zoom + panOffset.y)

    val pageAnnotations = remember(state.annotations, state.pageIndex) {
        state.annotations.filter { it.page == state.pageIndex }
    }
    val pageRegions = remember(state.regions, state.pageIndex) {
        state.regions.filter { it.page == state.pageIndex }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ForgeColors.RevuCanvasBg)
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
                    state.pageBitmap,
                    state.pageWidthPt,
                    state.pageHeightPt
                ) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        var isMultiTouch = false
                        var movedDistance = 0f
                        var lastPos = firstDown.position

                        val isStrokeTool = state.activeTool == ToolMode.MARKUP_PEN || state.activeTool == ToolMode.MARKUP_HIGHLIGHT
                        val isTapNoLoupe = state.activeTool == ToolMode.PAN_SELECT ||
                            state.activeTool == ToolMode.EDIT_PDF_TEXT ||
                            state.activeTool == ToolMode.DYNAMIC_FILL

                        if (isStrokeTool) {
                            liveFreehand = listOf(screenToPdf(firstDown.position))
                        } else if (!isTapNoLoupe) {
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
                                isMultiTouch = true
                                liveTouchPdfPt = null
                                liveSnap = null
                                liveFreehand = emptyList()

                                val z = event.calculateZoom()
                                val pan = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                val oldZoom = zoom
                                val newZoom = (oldZoom * z).coerceIn(0.15f, 45f)
                                val ratio = newZoom / oldZoom
                                panOffset = Offset(
                                    centroid.x - (centroid.x - panOffset.x) * ratio + pan.x,
                                    centroid.y - (centroid.y - panOffset.y) * ratio + pan.y
                                )
                                zoom = newZoom
                                onZoomPercentChanged(((newZoom / fitZoom.coerceAtLeast(0.01f)) * 100f).roundToInt())
                                event.changes.forEach { it.consume() }
                            } else if (!isMultiTouch) {
                                val change = event.changes.first()
                                val delta = change.position - lastPos
                                movedDistance += hypot(delta.x.toDouble(), delta.y.toDouble()).toFloat()
                                lastPos = change.position

                                when {
                                    isTapNoLoupe -> {
                                        panOffset += delta
                                        change.consume()
                                    }
                                    isStrokeTool -> {
                                        liveFreehand = liveFreehand + screenToPdf(change.position)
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

                        if (!isMultiTouch) {
                            when {
                                isTapNoLoupe -> {
                                    if (movedDistance < 16f) {
                                        onPointPlaced(screenToPdf(lastPos), false)
                                    }
                                }
                                isStrokeTool -> {
                                    if (liveFreehand.size >= 2) {
                                        onFreehandCommitted(liveFreehand, state.activeTool == ToolMode.MARKUP_HIGHLIGHT)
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
            if (baseImageBitmap != null) {
                val dstW = (state.pageWidthPt * zoom).roundToInt().coerceAtLeast(1)
                val dstH = (state.pageHeightPt * zoom).roundToInt().coerceAtLeast(1)
                val dstOffset = IntOffset(panOffset.x.roundToInt(), panOffset.y.roundToInt())

                drawRect(
                    color = Color(0x66000000),
                    topLeft = Offset(panOffset.x + 8f, panOffset.y + 10f),
                    size = Size(dstW.toFloat(), dstH.toFloat())
                )
                // 1. Base page overview (instant 60fps during fast pan/zoom)
                drawImage(
                    image = baseImageBitmap,
                    dstOffset = dstOffset,
                    dstSize = IntSize(dstW, dstH)
                )

                // 2. Razor-Sharp Dynamic High-Res Vector Tile Overlay (ZERO blur at any zoom!)
                val tile = state.highResTile
                if (!state.overlay.enabled && tile != null && tileImageBitmap != null && tile.pageIndex == state.pageIndex) {
                    val tl = pdfToScreen(PdfPoint(tile.pdfLeft, tile.pdfTop))
                    val br = pdfToScreen(PdfPoint(tile.pdfRight, tile.pdfBottom))
                    val tw = (br.x - tl.x).roundToInt().coerceAtLeast(1)
                    val th = (br.y - tl.y).roundToInt().coerceAtLeast(1)
                    drawImage(
                        image = tileImageBitmap,
                        dstOffset = IntOffset(tl.x.roundToInt(), tl.y.roundToInt()),
                        dstSize = IntSize(tw, th)
                    )
                }

                // 3. Highlight editable PDF text blocks when Edit PDF Text or Search is active
                if (state.activeTool == ToolMode.EDIT_PDF_TEXT || state.highlightedTextId != null) {
                    for (tb in state.detectedTexts) {
                        val isMatch = tb.id == state.highlightedTextId ||
                            (state.searchQuery.length >= 2 && tb.text.contains(state.searchQuery, ignoreCase = true))
                        val tl = pdfToScreen(PdfPoint(tb.rect.left, tb.rect.top))
                        val br = pdfToScreen(PdfPoint(tb.rect.right, tb.rect.bottom))
                        val boxColor = if (isMatch) ForgeColors.CadAmber else ForgeColors.RevuBlue
                        drawRect(
                            color = boxColor.copy(alpha = if (isMatch) 0.24f else 0.08f),
                            topLeft = tl,
                            size = Size((br.x - tl.x).coerceAtLeast(4f), (br.y - tl.y).coerceAtLeast(4f))
                        )
                        drawRect(
                            color = boxColor.copy(alpha = if (isMatch) 0.9f else 0.55f),
                            topLeft = tl,
                            size = Size((br.x - tl.x).coerceAtLeast(4f), (br.y - tl.y).coerceAtLeast(4f)),
                            style = Stroke(width = if (isMatch) 2.2f else 1.1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
                        )
                    }
                }

                // 4. Multi-Scale Viewports
                for (region in pageRegions) {
                    drawScaleRegion(region, { pdfToScreen(it) })
                }

                // 5. Saved Annotations & Rich Text Edits
                for (ann in pageAnnotations) {
                    val isSelected = ann.id == state.selectedAnnotationId
                    drawBlueprintAnnotation(ann, isSelected, { pdfToScreen(it) }, zoom, state)
                }

                // 6. Active Tool Preview
                drawInProgressTool(state, liveTouchPdfPt, liveFreehand, { pdfToScreen(it) })

                // 7. CAD Snap Reticle (Cyan Square = Endpoint/Midpoint, Amber Diamond = Wall Ink)
                liveSnap?.let { snap ->
                    if (snap.kind != SnapKind.NONE) {
                        val sPt = pdfToScreen(snap.point)
                        val reticleColor = when (snap.kind) {
                            SnapKind.CLOSE_LOOP -> ForgeColors.SteelBlue
                            SnapKind.WALL_INK -> ForgeColors.CadAmber
                            else -> ForgeColors.RevuBlue
                        }
                        if (snap.kind == SnapKind.WALL_INK) {
                            val dPath = Path().apply {
                                moveTo(sPt.x, sPt.y - 10f)
                                lineTo(sPt.x + 10f, sPt.y)
                                lineTo(sPt.x, sPt.y + 10f)
                                lineTo(sPt.x - 10f, sPt.y)
                                close()
                            }
                            drawPath(dPath, color = reticleColor, style = Stroke(width = 2.6f))
                        } else {
                            drawRect(
                                color = reticleColor,
                                topLeft = Offset(sPt.x - 10f, sPt.y - 10f),
                                size = Size(20f, 20f),
                                style = Stroke(width = 2.8f)
                            )
                        }
                        drawCircle(color = reticleColor, radius = 3.2f, center = sPt)
                    }
                }
            }
        }

        // ── Floating 3x Precision Loupe (uses crisp High-Res Tile when available!) ──
        val loupePt = liveTouchPdfPt
        if (loupePt != null && baseImageBitmap != null && state.activeTool != ToolMode.PAN_SELECT &&
            state.activeTool != ToolMode.MARKUP_PEN && state.activeTool != ToolMode.MARKUP_HIGHLIGHT &&
            state.activeTool != ToolMode.EDIT_PDF_TEXT
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 60.dp, end = 62.dp)
                    .size(122.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .border(2.dp, ForgeColors.RevuBlue, RoundedCornerShape(16.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tile = state.highResTile
                    val useTile = !state.overlay.enabled && tile != null && tileImageBitmap != null &&
                        tile.pageIndex == state.pageIndex &&
                        loupePt.x in tile.pdfLeft..tile.pdfRight &&
                        loupePt.y in tile.pdfTop..tile.pdfBottom

                    if (useTile && tile != null && tileImageBitmap != null) {
                        val bw = tileImageBitmap.width.toFloat()
                        val bh = tileImageBitmap.height.toFloat()
                        val pxX = ((loupePt.x - tile.pdfLeft) / (tile.pdfRight - tile.pdfLeft)) * bw
                        val pxY = ((loupePt.y - tile.pdfTop) / (tile.pdfBottom - tile.pdfTop)) * bh
                        val cropHalf = (min(bw, bh) / 7f).coerceIn(30f, 160f)
                        val sl = (pxX - cropHalf).roundToInt().coerceIn(0, (bw - 2).roundToInt())
                        val st = (pxY - cropHalf).roundToInt().coerceIn(0, (bh - 2).roundToInt())
                        val sw = (cropHalf * 2).roundToInt().coerceIn(2, bw.roundToInt() - sl)
                        val sh = (cropHalf * 2).roundToInt().coerceIn(2, bh.roundToInt() - st)
                        drawImage(tileImageBitmap, IntOffset(sl, st), IntSize(sw, sh), IntOffset.Zero, IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    } else {
                        val bw = baseImageBitmap.width.toFloat()
                        val bh = baseImageBitmap.height.toFloat()
                        val pxX = (loupePt.x / state.pageWidthPt) * bw
                        val pxY = (loupePt.y / state.pageHeightPt) * bh
                        val cropHalf = (min(bw, bh) / (zoom * 5f)).coerceIn(28f, 200f)
                        val sl = (pxX - cropHalf).roundToInt().coerceIn(0, (bw - 2).roundToInt())
                        val st = (pxY - cropHalf).roundToInt().coerceIn(0, (bh - 2).roundToInt())
                        val sw = (cropHalf * 2).roundToInt().coerceIn(2, bw.roundToInt() - sl)
                        val sh = (cropHalf * 2).roundToInt().coerceIn(2, bh.roundToInt() - st)
                        drawImage(baseImageBitmap, IntOffset(sl, st), IntSize(sw, sh), IntOffset.Zero, IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    }
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    drawLine(Color(0xCC2196F3), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1.5f)
                    drawLine(Color(0xCC2196F3), Offset(0f, cy), Offset(size.width, cy), strokeWidth = 1.5f)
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
    val snapRadiusPt = (20f / zoom).coerceIn(3f, 32f)
    val allowClose = (state.activeTool == ToolMode.MEASURE_AREA || state.activeTool == ToolMode.MEASURE_VOLUME) && !state.areaRectMode
    val snapped = SmartCadEngine.findSnap(
        raw = raw,
        pageAnnotations = pageAnnotations,
        inProgressPoints = state.inProgressPoints,
        snapRadiusPt = snapRadiusPt,
        enableSnap = state.snapEnabled,
        allowCloseLoop = allowClose,
        pageBitmap = state.pageBitmap,
        pageWidthPt = state.pageWidthPt,
        pageHeightPt = state.pageHeightPt
    )
    if (snapped.kind != SnapKind.NONE) return snapped

    if (state.orthoEnabled && state.inProgressPoints.isNotEmpty()) {
        return SnapResult(SmartCadEngine.applyOrtho(state.inProgressPoints.last(), raw, 45.0), SnapKind.NONE)
    }
    return SnapResult(raw, SnapKind.NONE)
}

private fun DrawScope.drawScaleRegion(region: ScaleRegion, toScreen: (PdfPoint) -> Offset) {
    val tl = toScreen(PdfPoint(region.x, region.y))
    val br = toScreen(PdfPoint(region.x + region.width, region.y + region.height))
    drawRect(Color(0x1438BDF8), tl, Size(br.x - tl.x, br.y - tl.y))
    drawRect(ForgeColors.RevuBlue, tl, Size(br.x - tl.x, br.y - tl.y), style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))))
    drawPillLabel("${region.name}: ${region.scale.label}", Offset(tl.x + 12f, tl.y - 10f), 0xFF0284C7)
}

private fun DrawScope.drawBlueprintAnnotation(
    ann: BlueprintAnnotation,
    selected: Boolean,
    toScreen: (PdfPoint) -> Offset,
    zoom: Float,
    state: StudioUiState
) {
    val baseColor = Color(ann.colorHex).copy(alpha = ann.opacity)
    val strokePx = (ann.strokeWidth * zoom).coerceIn(2f, 9f) + if (selected) 2f else 0f

    when (ann) {
        is BlueprintAnnotation.DistanceDim -> {
            drawDimensionShape(
                toScreen(ann.p1), toScreen(ann.p2),
                toScreen(ann.dimStart), toScreen(ann.dimEnd),
                ann.formattedText, baseColor, ann.colorHex, strokePx
            )
        }

        is BlueprintAnnotation.AreaMeasure -> {
            drawAreaPolygon(
                ann.points.map(toScreen),
                ann.holes.map { h -> h.map(toScreen) },
                ann.formattedText,
                if (ann.subject != "Area" && ann.subject != "Volume") ann.subject else null,
                baseColor, ann.colorHex, strokePx, ann.hatchEnabled
            )
            if (ann.showEdgeLengths && ann.points.size >= 3) {
                val scale = MeasurementEngine.resolveScaleAt(ann.page, MeasurementEngine.centroid(ann.points), state.docScale, state.regions)
                for (i in ann.points.indices) {
                    val a = ann.points[i]; val b = ann.points[(i + 1) % ann.points.size]
                    val sa = toScreen(a); val sb = toScreen(b)
                    if (hypot((sb.x - sa.x).toDouble(), (sb.y - sa.y).toDouble()) > 72.0) {
                        val len = MeasurementEngine.distancePt(a, b) / scale.pointsPerUnit
                        drawRotatedText(MeasurementEngine.formatLength(len, scale.unit, scale.feetInchesFraction), sa, sb, ann.colorHex, 20f)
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
                sPts.forEach { drawCircle(baseColor, 4.5f, it) }
                drawPillLabel(ann.formattedText, sPts.last() + Offset(12f, -14f), ann.colorHex)
            }
        }

        is BlueprintAnnotation.AngleMeasure -> {
            val s1 = toScreen(ann.leg1); val sv = toScreen(ann.vertex); val s2 = toScreen(ann.leg2)
            drawLine(baseColor, sv, s1, strokeWidth = strokePx, cap = StrokeCap.Round)
            drawLine(baseColor, sv, s2, strokeWidth = strokePx, cap = StrokeCap.Round)
            drawCircle(baseColor, 5f, sv)
            drawPillLabel(ann.formattedText, sv + Offset(26f, -18f), ann.colorHex)
        }

        is BlueprintAnnotation.CountPin -> {
            val c = toScreen(ann.point)
            val rad = (10f * zoom).coerceIn(13f, 24f)
            drawCircle(Color.White, rad + 2.5f, c)
            drawCircle(baseColor, rad, c)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = rad * 1.05f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            drawContext.canvas.nativeCanvas.drawText(ann.indexNumber.toString(), c.x, c.y + paint.textSize * 0.35f, paint)
        }

        is BlueprintAnnotation.RevCloud -> drawScallopedCloud(toScreen(ann.p1), toScreen(ann.p2), baseColor, strokePx)

        is BlueprintAnnotation.CalloutNote -> {
            val a = toScreen(ann.anchor); val b = toScreen(ann.boxPos)
            drawLine(baseColor, a, b, strokeWidth = strokePx, cap = StrokeCap.Round)
            drawArrowHead(b, a, baseColor, 14f)
            drawPillLabel(ann.text, b, ann.colorHex)
        }

        is BlueprintAnnotation.TextMarkup -> drawRichTextMarkup(ann, selected, toScreen, zoom)

        is BlueprintAnnotation.StampMarkup -> {
            val c = toScreen(ann.center)
            val w = max(130f, ann.stampTitle.length * 14f + 30f)
            val h = 48f
            val tl = Offset(c.x - w / 2f, c.y - h / 2f)
            drawRect(Color(0xEEFFFFFF), tl, Size(w, h))
            drawRect(baseColor, tl, Size(w, h), style = Stroke(3.2f))
            drawRect(baseColor, tl + Offset(4f, 4f), Size(w - 8f, h - 8f), style = Stroke(1.2f))
            val nc = drawContext.canvas.nativeCanvas
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ann.colorHex.toInt()
                textSize = 22f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ann.colorHex.toInt()
                textSize = 11f
                textAlign = Paint.Align.CENTER
            }
            nc.drawText(ann.stampTitle, c.x, c.y + 3f, tp)
            nc.drawText(ann.subtitle, c.x, c.y + 18f, sp)
        }

        is BlueprintAnnotation.HighlightPath -> {
            val sPts = ann.points.map(toScreen)
            if (sPts.size >= 2) {
                val p = Path().apply {
                    moveTo(sPts[0].x, sPts[0].y)
                    for (i in 1 until sPts.size) lineTo(sPts[i].x, sPts[i].y)
                }
                drawPath(p, color = Color(ann.colorHex).copy(alpha = 0.35f), style = Stroke((ann.strokeWidth * zoom).coerceIn(10f, 36f), cap = StrokeCap.Square, join = StrokeJoin.Round))
            }
        }

        is BlueprintAnnotation.FreehandPath -> {
            val sPts = ann.points.map(toScreen)
            if (sPts.size >= 2) {
                val p = Path().apply {
                    moveTo(sPts[0].x, sPts[0].y)
                    for (i in 1 until sPts.size) lineTo(sPts[i].x, sPts[i].y)
                }
                drawPath(p, color = baseColor, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        is BlueprintAnnotation.PhotoCapturePin -> {
            val c = toScreen(ann.point)
            drawCircle(Color.White, 16f, c)
            drawCircle(ForgeColors.RevuAccent, 13.5f, c)
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 11f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            drawContext.canvas.nativeCanvas.drawText("CAM", c.x, c.y + 4f, tp)
        }
    }
}

private fun DrawScope.drawRichTextMarkup(
    ann: BlueprintAnnotation.TextMarkup,
    selected: Boolean,
    toScreen: (PdfPoint) -> Offset,
    zoom: Float
) {
    val st = ann.style
    val pos = toScreen(ann.position)
    val fontSizePx = (st.fontSizePt * zoom).coerceIn(8f, 240f)

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = st.colorHex.toInt()
        textSize = fontSizePx
        typeface = st.font.toTypeface(st.bold, st.italic)
        isUnderlineText = st.underline
        isStrikeThruText = st.strikethrough
        textAlign = when (st.align) {
            TextAlignMode.LEFT -> Paint.Align.LEFT
            TextAlignMode.CENTER -> Paint.Align.CENTER
            TextAlignMode.RIGHT -> Paint.Align.RIGHT
        }
    }

    val lines = ann.text.split("\n")
    val lineH = fontSizePx * 1.24f
    val maxW = lines.maxOfOrNull { paint.measureText(it) }?.coerceAtLeast(24f) ?: 24f
    val totalH = lines.size * lineH

    // 1. Clean non-overlapping mask over original PDF text
    if (ann.maskRect != null) {
        val mTl = toScreen(PdfPoint(ann.maskRect.left - 1.5f, ann.maskRect.top - 1.5f))
        val mBr = toScreen(PdfPoint(ann.maskRect.right + 1.5f, ann.maskRect.bottom + 1.5f))
        drawRect(
            color = Color(st.bgColorHex),
            topLeft = mTl,
            size = Size((mBr.x - mTl.x).coerceAtLeast(maxW + 8f), (mBr.y - mTl.y).coerceAtLeast(totalH + 6f))
        )
    }

    val nc = drawContext.canvas.nativeCanvas
    nc.save()
    nc.translate(pos.x, pos.y)
    if (st.rotationDeg != 0f) nc.rotate(st.rotationDeg)

    val boxRect = RectF(-4f, -4f, maxW + 8f, totalH + 4f)
    if (!st.transparentBg && ann.maskRect == null) {
        val bgP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st.bgColorHex.toInt() }
        nc.drawRoundRect(boxRect, 6f, 6f, bgP)
    }
    if (st.showBorder || selected) {
        val brdP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (selected) 0xFF38BDF8.toInt() else st.colorHex.toInt()
            style = Paint.Style.STROKE
            strokeWidth = if (selected) 2.5f else 1.5f
        }
        nc.drawRoundRect(boxRect, 6f, 6f, brdP)
    }

    val drawX = when (st.align) {
        TextAlignMode.LEFT -> 2f
        TextAlignMode.CENTER -> maxW / 2f + 2f
        TextAlignMode.RIGHT -> maxW + 2f
    }
    lines.forEachIndexed { idx, line ->
        nc.drawText(line, drawX, fontSizePx + idx * lineH, paint)
    }
    nc.restore()
}

private fun DrawScope.drawInProgressTool(
    state: StudioUiState,
    livePoint: PdfPoint?,
    liveFreehand: List<PdfPoint>,
    toScreen: (PdfPoint) -> Offset
) {
    val color = Color(state.activeColorHex)
    val pts = state.inProgressPoints

    if ((state.activeTool == ToolMode.MARKUP_PEN || state.activeTool == ToolMode.MARKUP_HIGHLIGHT) && liveFreehand.size >= 2) {
        val sPts = liveFreehand.map(toScreen)
        val p = Path().apply {
            moveTo(sPts[0].x, sPts[0].y)
            for (i in 1 until sPts.size) lineTo(sPts[i].x, sPts[i].y)
        }
        val isHl = state.activeTool == ToolMode.MARKUP_HIGHLIGHT
        drawPath(p, color = color.copy(alpha = if (isHl) 0.35f else 1f), style = Stroke(if (isHl) 20f else 3.5f, cap = StrokeCap.Round))
        return
    }

    val previewPts = if (livePoint != null) pts + livePoint else pts

    when (state.activeTool) {
        ToolMode.CALIBRATE -> {
            if (previewPts.size >= 2) {
                val a = toScreen(previewPts[0]); val b = toScreen(previewPts[1])
                drawLine(ForgeColors.RevuBlue, a, b, strokeWidth = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)))
                drawCircle(ForgeColors.RevuBlue, 7f, a); drawCircle(ForgeColors.RevuBlue, 7f, b)
                drawPillLabel("Known Length", Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f - 18f), 0xFF0284C7)
            } else if (previewPts.size == 1) drawCircle(ForgeColors.RevuBlue, 8f, toScreen(previewPts[0]))
        }

        ToolMode.SCALE_REGION, ToolMode.VISUAL_SEARCH -> {
            if (previewPts.size >= 2) {
                val a = toScreen(previewPts[0]); val b = toScreen(previewPts[1])
                val tl = Offset(min(a.x, b.x), min(a.y, b.y))
                val sz = Size(abs(b.x - a.x), abs(b.y - a.y))
                val c = if (state.activeTool == ToolMode.VISUAL_SEARCH) ForgeColors.CadAmber else ForgeColors.RevuBlue
                drawRect(c.copy(alpha = 0.16f), tl, sz)
                drawRect(c, tl, sz, style = Stroke(2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
            } else if (previewPts.size == 1) drawCircle(ForgeColors.RevuBlue, 7f, toScreen(previewPts[0]))
        }

        ToolMode.MEASURE_LENGTH, ToolMode.MEASURE_DIMENSION -> {
            if (previewPts.size == 2) {
                val p1 = previewPts[0]; val p2 = previewPts[1]
                val mid = PdfPoint((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
                val sc = MeasurementEngine.resolveScaleAt(state.pageIndex, mid, state.docScale, state.regions)
                val txt = MeasurementEngine.formatLength(MeasurementEngine.distancePt(p1, p2) / sc.pointsPerUnit, sc.unit, sc.feetInchesFraction)
                drawDimensionShape(toScreen(p1), toScreen(p2), toScreen(p1), toScreen(p2), txt, color, state.activeColorHex, 3f)
            } else if (previewPts.size >= 3) {
                val preview = MeasurementEngine.computeOffsetDimension(state.pageIndex, previewPts[0], previewPts[1], previewPts[2], state.docScale, state.regions, state.activeColorHex)
                drawDimensionShape(toScreen(preview.p1), toScreen(preview.p2), toScreen(preview.dimStart), toScreen(preview.dimEnd), preview.formattedText, color, state.activeColorHex, 3f)
            } else if (previewPts.size == 1) drawCircle(color, 7f, toScreen(previewPts[0]))
        }

        ToolMode.MEASURE_AREA, ToolMode.MEASURE_VOLUME -> {
            if (state.areaRectMode && !state.isDrawingCutout && previewPts.size >= 2) {
                val a = previewPts[0]; val b = previewPts[1]
                val rect = listOf(PdfPoint(a.x, a.y), PdfPoint(b.x, a.y), PdfPoint(b.x, b.y), PdfPoint(a.x, b.y))
                val prev = MeasurementEngine.computeAreaAnnotation(state.pageIndex, rect, emptyList(), state.docScale, state.regions, state.activeColorHex)
                drawAreaPolygon(rect.map(toScreen), emptyList(), prev.formattedText, null, color, state.activeColorHex, 3f, true)
            } else if (state.isDrawingCutout) {
                val holes = if (previewPts.size >= 3) state.pendingAreaHoles + listOf(previewPts) else state.pendingAreaHoles
                val prev = MeasurementEngine.computeAreaAnnotation(state.pageIndex, state.pendingAreaOuter, holes, state.docScale, state.regions, state.activeColorHex)
                drawAreaPolygon(state.pendingAreaOuter.map(toScreen), holes.map { h -> h.map(toScreen) }, prev.formattedText, "Cutout Mode", color, state.activeColorHex, 3f, true)
            } else if (previewPts.size >= 3) {
                val prev = MeasurementEngine.computeAreaAnnotation(state.pageIndex, previewPts, emptyList(), state.docScale, state.regions, state.activeColorHex)
                drawAreaPolygon(previewPts.map(toScreen), emptyList(), prev.formattedText, null, color, state.activeColorHex, 3f, true)
            } else if (previewPts.size == 2) {
                drawLine(color, toScreen(previewPts[0]), toScreen(previewPts[1]), strokeWidth = 3f)
                previewPts.forEach { drawCircle(color, 6f, toScreen(it)) }
            } else if (previewPts.size == 1) drawCircle(color, 7f, toScreen(previewPts[0]))
        }

        ToolMode.MEASURE_PERIMETER -> {
            if (previewPts.size >= 2) {
                val sPts = previewPts.map(toScreen)
                val p = Path().apply {
                    moveTo(sPts[0].x, sPts[0].y)
                    for (i in 1 until sPts.size) lineTo(sPts[i].x, sPts[i].y)
                }
                drawPath(p, color = color, style = Stroke(3.2f, cap = StrokeCap.Round))
                val prev = MeasurementEngine.computePerimeterAnnotation(state.pageIndex, previewPts, state.docScale, state.regions, state.activeColorHex)
                drawPillLabel(prev.formattedText, sPts.last() + Offset(12f, -14f), state.activeColorHex)
            } else if (previewPts.size == 1) drawCircle(color, 7f, toScreen(previewPts[0]))
        }

        ToolMode.MEASURE_ANGLE -> {
            if (previewPts.size >= 3) {
                val s1 = toScreen(previewPts[0]); val sv = toScreen(previewPts[1]); val s2 = toScreen(previewPts[2])
                drawLine(color, sv, s1, strokeWidth = 3f)
                drawLine(color, sv, s2, strokeWidth = 3f)
                val deg = MeasurementEngine.computeAngleDeg(previewPts[0], previewPts[1], previewPts[2])
                drawPillLabel(String.format(java.util.Locale.US, "%.1f°", deg), sv + Offset(24f, -18f), state.activeColorHex)
            } else if (previewPts.size == 2) {
                drawLine(color, toScreen(previewPts[0]), toScreen(previewPts[1]), strokeWidth = 3f)
            } else if (previewPts.size == 1) drawCircle(color, 7f, toScreen(previewPts[0]))
        }

        ToolMode.MARKUP_CLOUD -> {
            if (previewPts.size >= 2) drawScallopedCloud(toScreen(previewPts[0]), toScreen(previewPts[1]), color, 3f)
            else if (previewPts.size == 1) drawCircle(color, 7f, toScreen(previewPts[0]))
        }

        ToolMode.MARKUP_CALLOUT -> {
            if (previewPts.size >= 2) {
                val a = toScreen(previewPts[0]); val b = toScreen(previewPts[1])
                drawLine(color, a, b, strokeWidth = 3f)
                drawArrowHead(b, a, color, 14f)
            } else if (previewPts.size == 1) drawCircle(color, 7f, toScreen(previewPts[0]))
        }

        else -> Unit
    }
}

private fun DrawScope.drawDimensionShape(
    p1: Offset, p2: Offset, dimStart: Offset, dimEnd: Offset,
    label: String, color: Color, colorHex: Long, strokePx: Float
) {
    if (hypot((dimStart.x - p1.x).toDouble(), (dimStart.y - p1.y).toDouble()) > 2.0) {
        drawLine(color.copy(alpha = 0.7f), p1, dimStart, strokeWidth = strokePx * 0.75f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
        drawLine(color.copy(alpha = 0.7f), p2, dimEnd, strokeWidth = strokePx * 0.75f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
    }
    drawLine(color, dimStart, dimEnd, strokeWidth = strokePx, cap = StrokeCap.Round)
    drawCircle(Color.White, 5f, dimStart)
    drawCircle(color, 5f, dimStart, style = Stroke(2.2f))
    drawCircle(Color.White, 5f, dimEnd)
    drawCircle(color, 5f, dimEnd, style = Stroke(2.2f))
    drawRotatedText(label, dimStart, dimEnd, colorHex, 26f)
}

private fun DrawScope.drawAreaPolygon(
    outer: List<Offset>, holes: List<List<Offset>>,
    label: String, subject: String?, color: Color, colorHex: Long, strokePx: Float, hatch: Boolean
) {
    if (outer.size < 3) return
    val outerPdf = outer.map { PdfPoint(it.x, it.y) }
    val holesPdf = holes.map { h -> h.map { PdfPoint(it.x, it.y) } }
    val (oOuter, oHoles) = MeasurementEngine.orientRingsForNonZeroFill(outerPdf, holesPdf)

    val combined = Path().apply {
        fillType = PathFillType.NonZero
        moveTo(oOuter[0].x, oOuter[0].y)
        for (i in 1 until oOuter.size) lineTo(oOuter[i].x, oOuter[i].y)
        close()
        for (hole in oHoles) {
            moveTo(hole[0].x, hole[0].y)
            for (i in 1 until hole.size) lineTo(hole[i].x, hole[i].y)
            close()
        }
    }

    drawPath(combined, color = color.copy(alpha = 0.16f))
    if (hatch) {
        val minX = outer.minOf { it.x }; val maxX = outer.maxOf { it.x }
        val minY = outer.minOf { it.y }; val maxY = outer.maxOf { it.y }
        clipPath(combined) {
            var x = minX - (maxY - minY)
            while (x < maxX + (maxY - minY)) {
                drawLine(color.copy(alpha = 0.24f), Offset(x, minY), Offset(x + (maxY - minY), maxY), 1.3f)
                x += 18f
            }
        }
    }
    drawPath(combined, color = color, style = Stroke(strokePx, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
    val cx = outer.map { it.x }.average().toFloat()
    val cy = outer.map { it.y }.average().toFloat()
    drawPillLabel(if (subject != null) "$subject: $label" else label, Offset(cx, cy), colorHex)
}

private fun DrawScope.drawScallopedCloud(p1: Offset, p2: Offset, color: Color, strokePx: Float) {
    val left = min(p1.x, p2.x); val right = max(p1.x, p2.x)
    val top = min(p1.y, p2.y); val bottom = max(p1.y, p2.y)
    if (right - left < 8f || bottom - top < 8f) return
    val corners = listOf(Offset(left, top), Offset(right, top), Offset(right, bottom), Offset(left, bottom))
    val path = Path()
    val step = 28f
    for (i in corners.indices) {
        val a = corners[i]; val b = corners[(i + 1) % corners.size]
        val len = hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat()
        val count = max(2, (len / step).roundToInt())
        val dx = (b.x - a.x) / count; val dy = (b.y - a.y) / count
        val seg = max(1f, hypot(dx.toDouble(), dy.toDouble()).toFloat())
        val nx = dy / seg * (step * 0.45f); val ny = -dx / seg * (step * 0.45f)
        for (k in 0 until count) {
            val sx = a.x + dx * k; val sy = a.y + dy * k
            val ex = a.x + dx * (k + 1); val ey = a.y + dy * (k + 1)
            if (i == 0 && k == 0) path.moveTo(sx, sy)
            path.quadraticBezierTo((sx + ex) / 2f + nx, (sy + ey) / 2f + ny, ex, ey)
        }
    }
    drawPath(path, color = color.copy(alpha = 0.08f))
    drawPath(path, color = color, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawArrowHead(from: Offset, to: Offset, color: Color, sizePx: Float) {
    val angle = atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())
    val path = Path().apply {
        moveTo(to.x, to.y)
        lineTo((to.x + sizePx * cos(angle + PI * 0.85)).toFloat(), (to.y + sizePx * sin(angle + PI * 0.85)).toFloat())
        lineTo((to.x + sizePx * cos(angle - PI * 0.85)).toFloat(), (to.y + sizePx * sin(angle - PI * 0.85)).toFloat())
        close()
    }
    drawPath(path, color = color)
}

private fun DrawScope.drawRotatedText(text: String, a: Offset, b: Offset, colorHex: Long, textSizePx: Float) {
    val midX = (a.x + b.x) / 2f
    val midY = (a.y + b.y) / 2f
    val deg = MeasurementEngine.readableAngleDeg(b.x - a.x, b.y - a.y)
    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorHex.toInt(); textSize = textSizePx; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(232, 255, 255, 255) }
    val w = tp.measureText(text)
    val nc = drawContext.canvas.nativeCanvas
    nc.save()
    nc.translate(midX, midY)
    nc.rotate(deg)
    nc.drawRoundRect(RectF(-w / 2f - 8f, -textSizePx - 8f, w / 2f + 8f, -4f), 8f, 8f, bg)
    nc.drawText(text, 0f, -10f, tp)
    nc.restore()
}

private fun DrawScope.drawPillLabel(text: String, center: Offset, accentHex: Long) {
    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentHex.toInt(); textSize = 24f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(238, 255, 255, 255) }
    val brd = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentHex.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f }
    val w = tp.measureText(text)
    val rect = RectF(center.x - w / 2f - 10f, center.y - 18f, center.x + w / 2f + 10f, center.y + 11f)
    val nc = drawContext.canvas.nativeCanvas
    nc.drawRoundRect(rect, 9f, 9f, bg)
    nc.drawRoundRect(rect, 9f, 9f, brd)
    nc.drawText(text, center.x, center.y + 4f, tp)
}
