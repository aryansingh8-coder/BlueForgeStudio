package com.blueforge.studio.model

import android.graphics.Bitmap
import java.util.UUID

enum class ToolMode(val label: String) {
    PAN_SELECT("Select"),
    CALIBRATE("Calibrate"),
    SCALE_REGION("Viewport"),
    MEASURE_DISTANCE("Dimension"),
    MEASURE_AREA("Area"),
    MEASURE_PERIMETER("Perimeter"),
    MEASURE_COUNT("Count"),
    MARKUP_CLOUD("Rev Cloud"),
    MARKUP_CALLOUT("Callout"),
    MARKUP_PEN("Pen")
}

enum class MeasureUnit(val symbol: String, val areaSymbol: String) {
    MM("mm", "m²"),
    CM("cm", "cm²"),
    M("m", "m²"),
    FT("ft", "ft²"),
    IN("in", "in²")
}

enum class MarkupStatus(val label: String, val colorHex: Long) {
    OPEN("Open", 0xFF38BDF8),
    IN_REVIEW("In Review", 0xFFF59E0B),
    APPROVED("Approved", 0xFF22C55E),
    REJECTED("Rejected", 0xFFEF4444);

    fun next(): MarkupStatus {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

data class PdfPoint(
    val x: Float,
    val y: Float
)

data class ScaleConfig(
    val pointsPerUnit: Double,
    val unit: MeasureUnit,
    val label: String = "1:100 (m)",
    val feetInchesFraction: Boolean = false
)

data class ScaleRegion(
    val id: String = UUID.randomUUID().toString(),
    val page: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val scale: ScaleConfig,
    val name: String = "Detail Viewport"
) {
    fun contains(pt: PdfPoint): Boolean {
        return pt.x >= x && pt.x <= x + width && pt.y >= y && pt.y <= y + height
    }
}

enum class SnapKind { NONE, ENDPOINT, MIDPOINT, CLOSE_LOOP }

data class SnapResult(
    val point: PdfPoint,
    val kind: SnapKind = SnapKind.NONE
)

sealed class BlueprintAnnotation {
    abstract val id: String
    abstract val page: Int
    abstract val subject: String
    abstract val status: MarkupStatus
    abstract val colorHex: Long
    abstract val strokeWidth: Float
    abstract val opacity: Float
    abstract val createdAt: Long

    data class DistanceDim(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Length",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFFEF4444,
        override val strokeWidth: Float = 1.6f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val p1: PdfPoint,
        val p2: PdfPoint,
        val dimStart: PdfPoint,
        val dimEnd: PdfPoint,
        val measureValue: Double,
        val unit: MeasureUnit,
        val formattedText: String
    ) : BlueprintAnnotation()

    data class AreaMeasure(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Area",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFFEF4444,
        override val strokeWidth: Float = 1.6f,
        override val opacity: Float = 0.9f,
        override val createdAt: Long = System.currentTimeMillis(),
        val points: List<PdfPoint>,
        val holes: List<List<PdfPoint>> = emptyList(),
        val showEdgeLengths: Boolean = true,
        val hatchEnabled: Boolean = true,
        val measureArea: Double,
        val unit: MeasureUnit,
        val formattedText: String
    ) : BlueprintAnnotation()

    data class PerimeterMeasure(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Perimeter",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFF0EA5E9,
        override val strokeWidth: Float = 1.8f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val points: List<PdfPoint>,
        val measureValue: Double,
        val unit: MeasureUnit,
        val formattedText: String
    ) : BlueprintAnnotation()

    data class CountPin(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Count",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFFF59E0B,
        override val strokeWidth: Float = 1.6f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val point: PdfPoint,
        val groupName: String = "Fixture",
        val indexNumber: Int = 1
    ) : BlueprintAnnotation()

    data class RevCloud(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Revision Cloud",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFFEF4444,
        override val strokeWidth: Float = 1.8f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val p1: PdfPoint,
        val p2: PdfPoint,
        val note: String = ""
    ) : BlueprintAnnotation()

    data class CalloutNote(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Callout",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFF38BDF8,
        override val strokeWidth: Float = 1.6f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val anchor: PdfPoint,
        val boxPos: PdfPoint,
        val text: String
    ) : BlueprintAnnotation()

    data class FreehandPath(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Pen Markup",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFFEF4444,
        override val strokeWidth: Float = 2.0f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val points: List<PdfPoint>
    ) : BlueprintAnnotation()
}

data class OverlayCompareState(
    val enabled: Boolean = false,
    val rev2FileName: String? = null,
    val offsetX: Int = 0,
    val offsetY: Int = 0,
    val overlayOpacity: Float = 0.85f,
    val diffBitmap: Bitmap? = null,
    val isComputing: Boolean = false
)

data class PendingCalibration(
    val p1: PdfPoint,
    val p2: PdfPoint,
    val pixelDistancePt: Double
)

data class PendingViewport(
    val p1: PdfPoint,
    val p2: PdfPoint
)

data class PendingCallout(
    val anchor: PdfPoint,
    val boxPos: PdfPoint
)
