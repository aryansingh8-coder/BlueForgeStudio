package com.blueforge.studio.engine

import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.MeasureUnit
import com.blueforge.studio.model.PdfPoint
import com.blueforge.studio.model.ScaleConfig
import com.blueforge.studio.model.ScaleRegion
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

object MeasurementEngine {

    // 72 PDF points = 1 inch = 25.4 mm -> 2.834645669 pt per mm on paper
    private const val PT_PER_MM = 72.0 / 25.4

    val PRESET_SCALES: List<ScaleConfig> = listOf(
        ScaleConfig(PT_PER_MM * 1000.0 / 20.0, MeasureUnit.M, "1:20 (m)"),
        ScaleConfig(PT_PER_MM * 1000.0 / 50.0, MeasureUnit.M, "1:50 (m)"),
        ScaleConfig(PT_PER_MM * 1000.0 / 100.0, MeasureUnit.M, "1:100 (m)"),
        ScaleConfig(PT_PER_MM * 1000.0 / 200.0, MeasureUnit.M, "1:200 (m)"),
        ScaleConfig(PT_PER_MM / 50.0, MeasureUnit.MM, "1:50 (mm)"),
        ScaleConfig(PT_PER_MM / 100.0, MeasureUnit.MM, "1:100 (mm)"),
        ScaleConfig(18.0, MeasureUnit.FT, "1/4\" = 1'-0\"", feetInchesFraction = true),
        ScaleConfig(9.0, MeasureUnit.FT, "1/8\" = 1'-0\"", feetInchesFraction = true),
        ScaleConfig(36.0, MeasureUnit.FT, "1/2\" = 1'-0\"", feetInchesFraction = true),
        ScaleConfig(72.0, MeasureUnit.IN, "1:1 (in)")
    )

    val DEFAULT_SCALE = PRESET_SCALES[2] // 1:100 (m)

    /**
     * Scale priority matching Bluebeam / Open PDF Studio:
     * Innermost ScaleRegion (Viewport) containing point -> Document scale.
     */
    fun resolveScaleAt(
        page: Int,
        point: PdfPoint,
        docScale: ScaleConfig,
        regions: List<ScaleRegion>
    ): ScaleConfig {
        val matching = regions.filter { it.page == page && it.contains(point) }
        if (matching.isNotEmpty()) {
            // Innermost (smallest area) region wins
            return matching.minBy { it.width * it.height }.scale
        }
        return docScale
    }

    fun distancePt(a: PdfPoint, b: PdfPoint): Double {
        return hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble())
    }

    fun polylineLengthPt(points: List<PdfPoint>): Double {
        if (points.size < 2) return 0.0
        var total = 0.0
        for (i in 0 until points.size - 1) {
            total += distancePt(points[i], points[i + 1])
        }
        return total
    }

    fun centroid(points: List<PdfPoint>): PdfPoint {
        if (points.isEmpty()) return PdfPoint(0f, 0f)
        var sx = 0f
        var sy = 0f
        for (p in points) {
            sx += p.x
            sy += p.y
        }
        return PdfPoint(sx / points.size, sy / points.size)
    }

    /**
     * Shoelace signed area in PDF pt².
     * Positive = clockwise in top-left Y-down screen space.
     */
    fun signedAreaPt2(points: List<PdfPoint>): Double {
        if (points.size < 3) return 0.0
        var sum = 0.0
        for (i in points.indices) {
            val j = (i + 1) % points.size
            sum += points[i].x.toDouble() * points[j].y.toDouble() -
                points[j].x.toDouble() * points[i].y.toDouble()
        }
        return sum * 0.5
    }

    /**
     * Orient outer ring CW (signedArea > 0) and holes CCW (signedArea < 0)
     * so NonZero winding fill always punches clean cutouts without inverting overlaps.
     */
    fun orientRingsForNonZeroFill(
        outer: List<PdfPoint>,
        holes: List<List<PdfPoint>>
    ): Pair<List<PdfPoint>, List<List<PdfPoint>>> {
        val orientedOuter = if (signedAreaPt2(outer) < 0) outer.reversed() else outer
        val orientedHoles = holes.filter { it.size >= 3 }.map { hole ->
            if (signedAreaPt2(hole) > 0) hole.reversed() else hole
        }
        return orientedOuter to orientedHoles
    }

    fun netAreaPt2(outer: List<PdfPoint>, holes: List<List<PdfPoint>>): Double {
        val outerArea = abs(signedAreaPt2(outer))
        val holesArea = holes.filter { it.size >= 3 }.sumOf { abs(signedAreaPt2(it)) }
        return (outerArea - holesArea).coerceAtLeast(0.0)
    }

    /**
     * Keep dimension labels upright and readable (never upside-down).
     */
    fun readableAngleDeg(dx: Float, dy: Float): Float {
        var deg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
        if (deg > 90f) deg -= 180f
        if (deg < -90f) deg += 180f
        return deg
    }

    fun formatLength(value: Double, unit: MeasureUnit, feetInchesFraction: Boolean = false): String {
        if (unit == MeasureUnit.FT && feetInchesFraction) {
            return formatFeetInches(value)
        }
        return when (unit) {
            MeasureUnit.MM -> String.format(Locale.US, "%d mm", value.roundToInt())
            MeasureUnit.CM -> String.format(Locale.US, "%.1f cm", value)
            MeasureUnit.M -> String.format(Locale.US, "%.2f m", value)
            MeasureUnit.FT -> String.format(Locale.US, "%.2f ft", value)
            MeasureUnit.IN -> String.format(Locale.US, "%.2f in", value)
        }
    }

    private fun formatFeetInches(feetDecimal: Double): String {
        val sign = if (feetDecimal < 0) "-" else ""
        val totalSixteenths = (abs(feetDecimal) * 12.0 * 16.0).roundToInt()
        val feet = totalSixteenths / (12 * 16)
        val remSixteenths = totalSixteenths % (12 * 16)
        val inches = remSixteenths / 16
        val frac = remSixteenths % 16
        val fracStr = when (frac) {
            0 -> ""
            8 -> " 1/2"
            4 -> " 1/4"
            12 -> " 3/4"
            2 -> " 1/8"
            6 -> " 3/8"
            10 -> " 5/8"
            14 -> " 7/8"
            else -> " $frac/16"
        }
        return "$sign$feet'-$inches$fracStr\""
    }

    fun formatArea(areaInUnitSq: Double, unit: MeasureUnit): String {
        // Architectural convention: mm² automatically converts to m²
        return if (unit == MeasureUnit.MM) {
            String.format(Locale.US, "%.2f m²", areaInUnitSq / 1_000_000.0)
        } else {
            String.format(Locale.US, "%.2f %s", areaInUnitSq, unit.areaSymbol)
        }
    }

    fun computeDistanceAnnotation(
        page: Int,
        p1: PdfPoint,
        p2: PdfPoint,
        offsetClick: PdfPoint,
        docScale: ScaleConfig,
        regions: List<ScaleRegion>,
        colorHex: Long
    ): BlueprintAnnotation.DistanceDim {
        val angle = atan2((p2.y - p1.y).toDouble(), (p2.x - p1.x).toDouble())
        val perpX = -kotlin.math.sin(angle).toFloat()
        val perpY = kotlin.math.cos(angle).toFloat()
        val perpDist = (offsetClick.x - p1.x) * perpX + (offsetClick.y - p1.y) * perpY

        val dimStart = PdfPoint(p1.x + perpDist * perpX, p1.y + perpDist * perpY)
        val dimEnd = PdfPoint(p2.x + perpDist * perpX, p2.y + perpDist * perpY)

        val mid = PdfPoint((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
        val scale = resolveScaleAt(page, mid, docScale, regions)
        val distPt = distancePt(p1, p2)
        val value = distPt / scale.pointsPerUnit
        val formatted = formatLength(value, scale.unit, scale.feetInchesFraction)

        return BlueprintAnnotation.DistanceDim(
            page = page,
            colorHex = colorHex,
            p1 = p1,
            p2 = p2,
            dimStart = dimStart,
            dimEnd = dimEnd,
            measureValue = value,
            unit = scale.unit,
            formattedText = formatted
        )
    }

    fun computeAreaAnnotation(
        page: Int,
        outerPoints: List<PdfPoint>,
        holes: List<List<PdfPoint>>,
        docScale: ScaleConfig,
        regions: List<ScaleRegion>,
        colorHex: Long
    ): BlueprintAnnotation.AreaMeasure {
        val c = centroid(outerPoints)
        val scale = resolveScaleAt(page, c, docScale, regions)
        val areaPt2 = netAreaPt2(outerPoints, holes)
        val areaVal = areaPt2 / (scale.pointsPerUnit * scale.pointsPerUnit)
        return BlueprintAnnotation.AreaMeasure(
            page = page,
            colorHex = colorHex,
            points = outerPoints,
            holes = holes,
            measureArea = areaVal,
            unit = scale.unit,
            formattedText = formatArea(areaVal, scale.unit)
        )
    }

    fun computePerimeterAnnotation(
        page: Int,
        points: List<PdfPoint>,
        docScale: ScaleConfig,
        regions: List<ScaleRegion>,
        colorHex: Long
    ): BlueprintAnnotation.PerimeterMeasure {
        val c = centroid(points)
        val scale = resolveScaleAt(page, c, docScale, regions)
        val lenPt = polylineLengthPt(points)
        val value = lenPt / scale.pointsPerUnit
        return BlueprintAnnotation.PerimeterMeasure(
            page = page,
            colorHex = colorHex,
            points = points,
            measureValue = value,
            unit = scale.unit,
            formattedText = formatLength(value, scale.unit, scale.feetInchesFraction)
        )
    }

    fun recalculateAll(
        annotations: List<BlueprintAnnotation>,
        docScale: ScaleConfig,
        regions: List<ScaleRegion>
    ): List<BlueprintAnnotation> {
        return annotations.map { ann ->
            when (ann) {
                is BlueprintAnnotation.DistanceDim -> {
                    val mid = PdfPoint((ann.p1.x + ann.p2.x) / 2f, (ann.p1.y + ann.p2.y) / 2f)
                    val scale = resolveScaleAt(ann.page, mid, docScale, regions)
                    val value = distancePt(ann.p1, ann.p2) / scale.pointsPerUnit
                    ann.copy(
                        measureValue = value,
                        unit = scale.unit,
                        formattedText = formatLength(value, scale.unit, scale.feetInchesFraction)
                    )
                }
                is BlueprintAnnotation.AreaMeasure -> {
                    val c = centroid(ann.points)
                    val scale = resolveScaleAt(ann.page, c, docScale, regions)
                    val areaVal = netAreaPt2(ann.points, ann.holes) / (scale.pointsPerUnit * scale.pointsPerUnit)
                    ann.copy(
                        measureArea = areaVal,
                        unit = scale.unit,
                        formattedText = formatArea(areaVal, scale.unit)
                    )
                }
                is BlueprintAnnotation.PerimeterMeasure -> {
                    val c = centroid(ann.points)
                    val scale = resolveScaleAt(ann.page, c, docScale, regions)
                    val value = polylineLengthPt(ann.points) / scale.pointsPerUnit
                    ann.copy(
                        measureValue = value,
                        unit = scale.unit,
                        formattedText = formatLength(value, scale.unit, scale.feetInchesFraction)
                    )
                }
                else -> ann
            }
        }
    }
}
