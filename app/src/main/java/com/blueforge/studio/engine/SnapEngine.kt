package com.blueforge.studio.engine

import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.PdfPoint
import com.blueforge.studio.model.SnapKind
import com.blueforge.studio.model.SnapResult
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

object SnapEngine {

    fun findSnap(
        raw: PdfPoint,
        pageAnnotations: List<BlueprintAnnotation>,
        inProgressPoints: List<PdfPoint>,
        snapRadiusPt: Float,
        enableSnap: Boolean,
        allowCloseLoop: Boolean = false
    ): SnapResult {
        // Magnetic close-loop snap to first polygon vertex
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

        // Check in-progress vertices
        for (p in inProgressPoints) {
            testCandidate(p, SnapKind.ENDPOINT)
        }

        // Check existing annotations (endpoints & midpoints)
        for (ann in pageAnnotations) {
            when (ann) {
                is BlueprintAnnotation.DistanceDim -> {
                    testCandidate(ann.p1, SnapKind.ENDPOINT)
                    testCandidate(ann.p2, SnapKind.ENDPOINT)
                    testCandidate(
                        PdfPoint((ann.p1.x + ann.p2.x) / 2f, (ann.p1.y + ann.p2.y) / 2f),
                        SnapKind.MIDPOINT
                    )
                }
                is BlueprintAnnotation.AreaMeasure -> {
                    for (i in ann.points.indices) {
                        val a = ann.points[i]
                        val b = ann.points[(i + 1) % ann.points.size]
                        testCandidate(a, SnapKind.ENDPOINT)
                        testCandidate(PdfPoint((a.x + b.x) / 2f, (a.y + b.y) / 2f), SnapKind.MIDPOINT)
                    }
                    for (hole in ann.holes) {
                        for (p in hole) testCandidate(p, SnapKind.ENDPOINT)
                    }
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
                is BlueprintAnnotation.CountPin -> testCandidate(ann.point, SnapKind.ENDPOINT)
                is BlueprintAnnotation.CalloutNote -> testCandidate(ann.anchor, SnapKind.ENDPOINT)
                is BlueprintAnnotation.RevCloud -> {
                    testCandidate(ann.p1, SnapKind.ENDPOINT)
                    testCandidate(ann.p2, SnapKind.ENDPOINT)
                }
                is BlueprintAnnotation.FreehandPath -> Unit
            }
        }

        return if (bestPoint != null) SnapResult(bestPoint!!, bestKind) else SnapResult(raw, SnapKind.NONE)
    }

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
}
