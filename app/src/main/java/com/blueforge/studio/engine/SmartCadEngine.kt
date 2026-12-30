package com.blueforge.studio.engine

import android.graphics.Bitmap
import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.PdfPoint
import com.blueforge.studio.model.PdfRect
import com.blueforge.studio.model.SnapKind
import com.blueforge.studio.model.SnapResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object SmartCadEngine {

    fun findSnap(
        raw: PdfPoint,
        pageAnnotations: List<BlueprintAnnotation>,
        inProgressPoints: List<PdfPoint>,
        snapRadiusPt: Float,
        enableSnap: Boolean,
        allowCloseLoop: Boolean = false,
        pageBitmap: Bitmap? = null,
        pageWidthPt: Float = 612f,
        pageHeightPt: Float = 792f
    ): SnapResult {
        if (allowCloseLoop && inProgressPoints.size >= 3) {
            val first = inProgressPoints.first()
            if (hypot((raw.x - first.x).toDouble(), (raw.y - first.y).toDouble()) <= snapRadiusPt * 1.25) {
                return SnapResult(first, SnapKind.CLOSE_LOOP)
            }
        }

        if (!enableSnap) return SnapResult(raw, SnapKind.NONE)

        var bestPoint: PdfPoint? = null
        var bestKind = SnapKind.NONE
        var bestDist = snapRadiusPt.toDouble()

        fun testCandidate(pt: PdfPoint, kind: SnapKind) {
            val d = hypot((raw.x - pt.x).toDouble(), (raw.y - pt.y).toDouble())
            if (d < bestDist) {
                bestDist = d
                bestPoint = pt
                bestKind = kind
            }
        }

        for (p in inProgressPoints) testCandidate(p, SnapKind.ENDPOINT)

        for (ann in pageAnnotations) {
            when (ann) {
                is BlueprintAnnotation.DistanceDim -> {
                    testCandidate(ann.p1, SnapKind.ENDPOINT)
                    testCandidate(ann.p2, SnapKind.ENDPOINT)
                    testCandidate(PdfPoint((ann.p1.x + ann.p2.x) / 2f, (ann.p1.y + ann.p2.y) / 2f), SnapKind.MIDPOINT)
                }
                is BlueprintAnnotation.AreaMeasure -> {
                    for (i in ann.points.indices) {
                        val a = ann.points[i]
                        val b = ann.points[(i + 1) % ann.points.size]
                        testCandidate(a, SnapKind.ENDPOINT)
                        testCandidate(PdfPoint((a.x + b.x) / 2f, (a.y + b.y) / 2f), SnapKind.MIDPOINT)
                    }
                    ann.holes.forEach { h -> h.forEach { testCandidate(it, SnapKind.ENDPOINT) } }
                }
                is BlueprintAnnotation.PerimeterMeasure -> {
                    for (i in ann.points.indices) {
                        testCandidate(ann.points[i], SnapKind.ENDPOINT)
                        if (i + 1 < ann.points.size) {
                            val a = ann.points[i]
                            val b = ann.points[i + 1]
                            testCandidate(PdfPoint((a.x + b.x) / 2f, (a.y + b.y) / 2f), SnapKind.MIDPOINT)
                        }
                    }
                }
                is BlueprintAnnotation.AngleMeasure -> {
                    testCandidate(ann.leg1, SnapKind.ENDPOINT)
                    testCandidate(ann.vertex, SnapKind.ENDPOINT)
                    testCandidate(ann.leg2, SnapKind.ENDPOINT)
                }
                is BlueprintAnnotation.CountPin -> testCandidate(ann.point, SnapKind.ENDPOINT)
                is BlueprintAnnotation.CalloutNote -> testCandidate(ann.anchor, SnapKind.ENDPOINT)
                is BlueprintAnnotation.RevCloud -> {
                    testCandidate(ann.p1, SnapKind.ENDPOINT)
                    testCandidate(ann.p2, SnapKind.ENDPOINT)
                }
                else -> Unit
            }
        }

        if (bestPoint != null) return SnapResult(bestPoint!!, bestKind)

        if (pageBitmap != null && pageWidthPt > 0f && pageHeightPt > 0f) {
            val inkSnap = snapToBlueprintInk(raw, pageBitmap, pageWidthPt, pageHeightPt, snapRadiusPt * 0.65f)
            if (inkSnap != null) return SnapResult(inkSnap, SnapKind.WALL_INK)
        }

        return SnapResult(raw, SnapKind.NONE)
    }

    private fun snapToBlueprintInk(
        raw: PdfPoint,
        bmp: Bitmap,
        pageW: Float,
        pageH: Float,
        radiusPt: Float
    ): PdfPoint? {
        val sx = bmp.width / pageW
        val sy = bmp.height / pageH
        val cx = (raw.x * sx).roundToInt()
        val cy = (raw.y * sy).roundToInt()
        val r = (radiusPt * min(sx, sy)).roundToInt().coerceIn(4, 18)

        val x0 = (cx - r).coerceAtLeast(1)
        val y0 = (cy - r).coerceAtLeast(1)
        val x1 = (cx + r).coerceAtMost(bmp.width - 2)
        val y1 = (cy + r).coerceAtMost(bmp.height - 2)
        val w = x1 - x0 + 1
        val h = y1 - y0 + 1
        if (w < 3 || h < 3) return null

        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, x0, y0, w, h)

        var bestScore = 0.0
        var bestX = -1
        var bestY = -1

        for (py in 1 until h - 1) {
            for (px in 1 until w - 1) {
                val lum = pixelLum(pixels[py * w + px])
                if (lum > 145) continue

                val lL = pixelLum(pixels[py * w + (px - 1)])
                val lR = pixelLum(pixels[py * w + (px + 1)])
                val lU = pixelLum(pixels[(py - 1) * w + px])
                val lD = pixelLum(pixels[(py + 1) * w + px])
                val hEdge = (lL < 145 || lR < 145)
                val vEdge = (lU < 145 || lD < 145)
                val cornerBonus = if (hEdge && vEdge) 2.2 else 1.0

                val dist = hypot((x0 + px - cx).toDouble(), (y0 + py - cy).toDouble())
                val darkness = (255 - lum) / 255.0
                val score = (darkness * cornerBonus) / (1.0 + dist * 0.28)
                if (score > bestScore) {
                    bestScore = score
                    bestX = x0 + px
                    bestY = y0 + py
                }
            }
        }
        return if (bestX >= 0) PdfPoint(bestX / sx, bestY / sy) else null
    }

    private fun pixelLum(c: Int): Int =
        (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8

    fun applyOrtho(anchor: PdfPoint, raw: PdfPoint, incrementDeg: Double = 45.0): PdfPoint {
        val dx = (raw.x - anchor.x).toDouble()
        val dy = (raw.y - anchor.y).toDouble()
        val len = hypot(dx, dy)
        if (len < 1e-3) return raw
        val deg = atan2(dy, dx) * 180.0 / PI
        val snappedDeg = (deg / incrementDeg).roundToInt() * incrementDeg
        val rad = snappedDeg * PI / 180.0
        return PdfPoint(
            (anchor.x + len * cos(rad)).toFloat(),
            (anchor.y + len * sin(rad)).toFloat()
        )
    }

    suspend fun computeDynamicFillPolygon(
        bitmap: Bitmap,
        seedPdf: PdfPoint,
        pageWidthPt: Float,
        pageHeightPt: Float,
        inkThreshold: Int = 185,
        gapBridgePx: Int = 1
    ): List<PdfPoint>? = withContext(Dispatchers.Default) {
        val maxWork = 1100
        val scaleDown = min(1f, maxWork.toFloat() / max(bitmap.width, bitmap.height).toFloat())
        val w = (bitmap.width * scaleDown).roundToInt().coerceAtLeast(16)
        val h = (bitmap.height * scaleDown).roundToInt().coerceAtLeast(16)
        val workBmp = if (scaleDown < 0.99f) Bitmap.createScaledBitmap(bitmap, w, h, true) else bitmap

        val pixels = IntArray(w * h)
        workBmp.getPixels(pixels, 0, w, 0, 0, w, h)
        if (workBmp !== bitmap) workBmp.recycle()

        val rawWall = BooleanArray(w * h) { idx -> pixelLum(pixels[idx]) < inkThreshold }
        val wall = if (gapBridgePx > 0) dilateWalls(rawWall, w, h, gapBridgePx) else rawWall

        val sx = (seedPdf.x / pageWidthPt * w).roundToInt().coerceIn(1, w - 2)
        val sy = (seedPdf.y / pageHeightPt * h).roundToInt().coerceIn(1, h - 2)
        if (wall[sy * w + sx]) return@withContext null

        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0
        val startIdx = sy * w + sx
        visited[startIdx] = true
        queue[tail++] = startIdx

        var hitBorder = false
        var minX = sx
        var maxX = sx
        var minY = sy
        var maxY = sy
        val maxFillPixels = (w * h * 0.45).toInt()

        while (head < tail) {
            val cur = queue[head++]
            val cx = cur % w
            val cy = cur / w
            if (cx <= 1 || cx >= w - 2 || cy <= 1 || cy >= h - 2 || tail > maxFillPixels) {
                hitBorder = true
                break
            }
            if (cx < minX) minX = cx
            if (cx > maxX) maxX = cx
            if (cy < minY) minY = cy
            if (cy > maxY) maxY = cy

            val n1 = cur - 1
            if (!visited[n1] && !wall[n1]) { visited[n1] = true; queue[tail++] = n1 }
            val n2 = cur + 1
            if (!visited[n2] && !wall[n2]) { visited[n2] = true; queue[tail++] = n2 }
            val n3 = cur - w
            if (!visited[n3] && !wall[n3]) { visited[n3] = true; queue[tail++] = n3 }
            val n4 = cur + w
            if (!visited[n4] && !wall[n4]) { visited[n4] = true; queue[tail++] = n4 }
        }

        if (hitBorder || tail < 60) return@withContext null

        val contour = traceOuterContour(visited, w, h, minX, maxX, minY, maxY)
        if (contour.size < 4) return@withContext null

        val simplified = douglasPeucker(contour, epsilon = 3.2)
        if (simplified.size < 3) return@withContext null

        val ptPerPxX = pageWidthPt / w.toFloat()
        val ptPerPxY = pageHeightPt / h.toFloat()
        simplified.map { (px, py) -> PdfPoint(px * ptPerPxX, py * ptPerPxY) }
    }

    private fun dilateWalls(src: BooleanArray, w: Int, h: Int, radius: Int): BooleanArray {
        val dst = BooleanArray(w * h)
        for (y in 0 until h) {
            val y0 = (y - radius).coerceAtLeast(0)
            val y1 = (y + radius).coerceAtMost(h - 1)
            for (x in 0 until w) {
                if (src[y * w + x]) {
                    val x0 = (x - radius).coerceAtLeast(0)
                    val x1 = (x + radius).coerceAtMost(w - 1)
                    for (ny in y0..y1) {
                        val row = ny * w
                        for (nx in x0..x1) dst[row + nx] = true
                    }
                }
            }
        }
        return dst
    }

    private fun traceOuterContour(
        mask: BooleanArray,
        w: Int,
        h: Int,
        minX: Int,
        maxX: Int,
        minY: Int,
        maxY: Int
    ): List<Pair<Float, Float>> {
        var startX = -1
        var startY = -1
        outer@ for (y in minY..maxY) {
            for (x in minX..maxX) {
                if (mask[y * w + x]) {
                    startX = x
                    startY = y
                    break@outer
                }
            }
        }
        if (startX < 0) return emptyList()

        val dx = intArrayOf(-1, -1, 0, 1, 1, 1, 0, -1)
        val dy = intArrayOf(0, -1, -1, -1, 0, 1, 1, 1)

        val result = ArrayList<Pair<Float, Float>>(512)
        var cx = startX
        var cy = startY
        var dir = 0
        var steps = 0
        val maxSteps = (maxX - minX + maxY - minY + 4) * 6

        while (steps++ < maxSteps) {
            result.add(cx.toFloat() to cy.toFloat())
            var found = false
            for (k in 0 until 8) {
                val nd = (dir + k) % 8
                val nx = cx + dx[nd]
                val ny = cy + dy[nd]
                if (nx in 0 until w && ny in 0 until h && mask[ny * w + nx]) {
                    cx = nx
                    cy = ny
                    dir = (nd + 5) % 8
                    found = true
                    break
                }
            }
            if (!found || (cx == startX && cy == startY && result.size > 3)) break
        }
        return result
    }

    private fun douglasPeucker(pts: List<Pair<Float, Float>>, epsilon: Double): List<Pair<Float, Float>> {
        if (pts.size < 4) return pts
        var maxDist = 0.0
        var index = 0
        val first = pts.first()
        val last = pts.last()
        for (i in 1 until pts.lastIndex) {
            val d = pointLineDistance(pts[i], first, last)
            if (d > maxDist) {
                maxDist = d
                index = i
            }
        }
        return if (maxDist > epsilon) {
            val left = douglasPeucker(pts.subList(0, index + 1), epsilon)
            val right = douglasPeucker(pts.subList(index, pts.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(first, last)
        }
    }

    private fun pointLineDistance(p: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>): Double {
        val dx = (b.first - a.first).toDouble()
        val dy = (b.second - a.second).toDouble()
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-6) return hypot((p.first - a.first).toDouble(), (p.second - a.second).toDouble())
        val t = (((p.first - a.first) * dx + (p.second - a.second) * dy) / lenSq).coerceIn(0.0, 1.0)
        return hypot(p.first - (a.first + t * dx), p.second - (a.second + t * dy))
    }

    suspend fun findVisualMatches(
        bitmap: Bitmap,
        templatePdfRect: PdfRect,
        pageWidthPt: Float,
        pageHeightPt: Float,
        minCorrelation: Double = 0.72,
        maxResults: Int = 80
    ): List<PdfPoint> = withContext(Dispatchers.Default) {
        val maxWork = 760
        val scaleDown = min(1f, maxWork.toFloat() / max(bitmap.width, bitmap.height).toFloat())
        val w = (bitmap.width * scaleDown).roundToInt().coerceAtLeast(32)
        val h = (bitmap.height * scaleDown).roundToInt().coerceAtLeast(32)
        val workBmp = if (scaleDown < 0.99f) Bitmap.createScaledBitmap(bitmap, w, h, true) else bitmap

        val pixels = IntArray(w * h)
        workBmp.getPixels(pixels, 0, w, 0, 0, w, h)
        if (workBmp !== bitmap) workBmp.recycle()

        val img = FloatArray(w * h) { idx -> (255 - pixelLum(pixels[idx])).toFloat() }

        val tx0 = (templatePdfRect.left / pageWidthPt * w).roundToInt().coerceIn(0, w - 6)
        val ty0 = (templatePdfRect.top / pageHeightPt * h).roundToInt().coerceIn(0, h - 6)
        val tx1 = (templatePdfRect.right / pageWidthPt * w).roundToInt().coerceIn(tx0 + 6, w - 1)
        val ty1 = (templatePdfRect.bottom / pageHeightPt * h).roundToInt().coerceIn(ty0 + 6, h - 1)
        val tw = (tx1 - tx0).coerceIn(6, 96)
        val th = (ty1 - ty0).coerceIn(6, 96)

        val tmpl = FloatArray(tw * th)
        var tSum = 0.0
        for (y in 0 until th) {
            for (x in 0 until tw) {
                val v = img[(ty0 + y) * w + (tx0 + x)]
                tmpl[y * tw + x] = v
                tSum += v
            }
        }
        val tMean = tSum / (tw * th)
        var tVar = 0.0
        for (i in tmpl.indices) {
            val d = tmpl[i] - tMean
            tmpl[i] = d.toFloat()
            tVar += d * d
        }
        if (tVar < 200.0) return@withContext emptyList()
        val tNorm = sqrt(tVar)

        val step = max(2, min(tw, th) / 6)
        data class Hit(val cx: Int, val cy: Int, val score: Double)
        val candidates = ArrayList<Hit>()

        var y = 0
        while (y <= h - th) {
            var x = 0
            while (x <= w - tw) {
                var sum = 0.0
                var sumSq = 0.0
                var dot = 0.0
                for (ky in 0 until th step 2) {
                    val rowImg = (y + ky) * w + x
                    val rowT = ky * tw
                    for (kx in 0 until tw step 2) {
                        val v = img[rowImg + kx].toDouble()
                        sum += v
                        sumSq += v * v
                        dot += v * tmpl[rowT + kx]
                    }
                }
                val n = ((th + 1) / 2) * ((tw + 1) / 2)
                val mean = sum / n
                val variance = (sumSq - n * mean * mean).coerceAtLeast(1.0)
                val ncc = (dot * 4.0) / (tNorm * sqrt(variance * 4.0))
                if (ncc >= minCorrelation) {
                    candidates.add(Hit(x + tw / 2, y + th / 2, ncc))
                }
                x += step
            }
            y += step
        }

        val sorted = candidates.sortedByDescending { it.score }
        val accepted = ArrayList<Hit>()
        val minDist = max(tw, th) * 0.72
        for (c in sorted) {
            if (accepted.size >= maxResults) break
            if (accepted.none { hypot((it.cx - c.cx).toDouble(), (it.cy - c.cy).toDouble()) < minDist }) {
                accepted.add(c)
            }
        }

        val ptPerPxX = pageWidthPt / w.toFloat()
        val ptPerPxY = pageHeightPt / h.toFloat()
        accepted.map { PdfPoint(it.cx * ptPerPxX, it.cy * ptPerPxY) }
    }
}
