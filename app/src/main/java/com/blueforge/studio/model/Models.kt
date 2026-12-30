package com.blueforge.studio.model

import android.graphics.Bitmap
import android.graphics.Typeface
import java.util.UUID

enum class LeftPanelTab(val title: String) {
    NONE("None"),
    THUMBNAILS("Thumbnails"),
    TOOL_CHEST("Tool Chest"),
    LAYERS("Layers"),
    MEASUREMENTS("Measure"),
    SEARCH("Search")
}

enum class ToolMode(val label: String, val shortHint: String) {
    PAN_SELECT("Select / Pan", "Pan & Pinch Zoom • Tap markup or text to edit"),
    EDIT_PDF_TEXT("Edit PDF Text", "Tap any text on the blueprint to edit cleanly"),
    TEXT_BOX("Text Box", "Tap where to place a formatted Text Box"),
    CALIBRATE("Calibrate Scale", "Tap 2 endpoints of a known wall (e.g. 10'-0\")"),
    SCALE_REGION("Scale Viewport", "Tap 2 opposite corners for a detail scale box"),
    MEASURE_LENGTH("Length (2-Tap)", "Tap Point A then Point B for instant length"),
    MEASURE_DIMENSION("Dimension (3-Tap)", "Tap A, then B, then C for offset dimension line"),
    MEASURE_AREA("Area", "Tap room corners (or toggle Rect / Cutout)"),
    DYNAMIC_FILL("Dynamic Fill", "Tap inside any enclosed room to auto-fill area"),
    MEASURE_PERIMETER("Perimeter", "Tap polyline points, then tap Done"),
    MEASURE_VOLUME("Volume", "Tap area corners, then enter Depth for volume"),
    MEASURE_ANGLE("Angle", "Tap Leg 1, Vertex, then Leg 2"),
    MEASURE_COUNT("Count", "Tap blueprint to drop numbered Count pins"),
    VISUAL_SEARCH("VisualSearch", "Tap 2 corners around a symbol to auto-count all matches"),
    MARKUP_CLOUD("Rev Cloud", "Tap 2 opposite corners for Revision Cloud"),
    MARKUP_CALLOUT("Callout", "Tap Arrow Tip, then tap Callout Note position"),
    MARKUP_HIGHLIGHT("Highlight", "Drag to highlight text or walls"),
    MARKUP_PEN("Pen", "Draw freehand • 2-finger pinch to zoom"),
    STAMP("Stamp", "Tap blueprint to place selected AEC Stamp"),
    PHOTO_PIN("Photo Capture", "Tap blueprint to pin a site photo")
}

enum class MeasureUnit(val symbol: String, val areaSymbol: String, val volumeSymbol: String) {
    MM("mm", "m²", "m³"),
    CM("cm", "cm²", "m³"),
    M("m", "m²", "m³"),
    FT("ft", "ft²", "ft³"),
    IN("in", "in²", "ft³")
}

enum class MarkupStatus(val label: String, val colorHex: Long) {
    OPEN("Open", 0xFF38BDF8),
    IN_REVIEW("In Review", 0xFFF59E0B),
    APPROVED("Approved", 0xFF60A5FA),
    REJECTED("Rejected", 0xFFEF4444);

    fun next(): MarkupStatus {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class TextAlignMode(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

enum class ForgeFontFamily(
    val displayName: String,
    val category: String,
    val androidFamily: String,
    val defaultBold: Boolean = false,
    val pdfBase: String = "HELVETICA"
) {
    ARCHITECT_SANS("Architect Sans", "CAD", "sans-serif-condensed", false, "HELVETICA"),
    CAD_TECHNICAL("CAD Technical", "CAD", "monospace", false, "COURIER"),
    DRAFTING_LIGHT("Drafting Light", "CAD", "sans-serif-light", false, "HELVETICA"),
    DRAFTING_THIN("Drafting Thin", "CAD", "sans-serif-thin", false, "HELVETICA"),
    ENGINEERING_BOLD("Engineering Bold", "CAD", "sans-serif-condensed", true, "HELVETICA"),
    BLUEPRINT_MONO("Blueprint Mono", "CAD", "serif-monospace", false, "COURIER"),
    HELVETICA_CLEAN("Helvetica Clean", "Sans", "sans-serif", false, "HELVETICA"),
    ROBOTO_REGULAR("Roboto Regular", "Sans", "sans-serif", false, "HELVETICA"),
    ROBOTO_MEDIUM("Roboto Medium", "Sans", "sans-serif-medium", false, "HELVETICA"),
    ROBOTO_BLACK("Roboto Black", "Sans", "sans-serif-black", true, "HELVETICA"),
    CONDENSED_CLEAN("Condensed Clean", "Sans", "sans-serif-condensed-light", false, "HELVETICA"),
    CONDENSED_MEDIUM("Condensed Medium", "Sans", "sans-serif-condensed-medium", false, "HELVETICA"),
    MODERN_GROTESK("Modern Grotesk", "Sans", "sans-serif", false, "HELVETICA"),
    SWISS_LABEL("Swiss Label", "Sans", "sans-serif-medium", true, "HELVETICA"),
    TIMES_CLASSIC("Times Classic", "Serif", "serif", false, "TIMES"),
    GEORGIA_SPEC("Georgia Spec", "Serif", "serif", false, "TIMES"),
    ROMAN_TITLE("Roman Title", "Serif", "serif", true, "TIMES"),
    EDITORIAL_SERIF("Editorial Serif", "Serif", "serif", false, "TIMES"),
    COURIER_CODE("Courier Spec", "Mono", "monospace", false, "COURIER"),
    COURIER_BOLD("Courier Bold", "Mono", "monospace", true, "COURIER"),
    CONSOLE_GRID("Console Grid", "Mono", "monospace", false, "COURIER"),
    SPEC_NOTE("Spec Note", "Display", "casual", false, "HELVETICA"),
    HAND_SKETCH("Hand Sketch", "Display", "casual", false, "HELVETICA"),
    SIGNATURE_SCRIPT("Signature Script", "Display", "cursive", false, "TIMES");

    fun toTypeface(bold: Boolean, italic: Boolean): Typeface {
        val isBold = bold || defaultBold
        val style = when {
            isBold && italic -> Typeface.BOLD_ITALIC
            isBold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return runCatching {
            Typeface.create(androidFamily, style)
        }.getOrElse {
            when (pdfBase) {
                "TIMES" -> Typeface.create(Typeface.SERIF, style)
                "COURIER" -> Typeface.create(Typeface.MONOSPACE, style)
                else -> Typeface.create(Typeface.SANS_SERIF, style)
            }
        }
    }
}

data class RichTextStyle(
    val font: ForgeFontFamily = ForgeFontFamily.ARCHITECT_SANS,
    val fontSizePt: Float = 12f,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val colorHex: Long = 0xFF0F172A,
    val bgColorHex: Long = 0xFFFFFFFF,
    val transparentBg: Boolean = false,
    val showBorder: Boolean = false,
    val align: TextAlignMode = TextAlignMode.LEFT,
    val rotationDeg: Float = 0f
)

data class PdfPoint(
    val x: Float,
    val y: Float
)

data class PdfRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(1f)
    val height: Float get() = (bottom - top).coerceAtLeast(1f)
    fun contains(pt: PdfPoint, pad: Float = 6f): Boolean {
        return pt.x >= left - pad && pt.x <= right + pad && pt.y >= top - pad && pt.y <= bottom + pad
    }
}

data class DetectedPdfText(
    val id: String,
    val page: Int,
    val rect: PdfRect,
    val fontSizePt: Float,
    val text: String
)

data class PdfLayerItem(
    val name: String,
    val enabled: Boolean
)

data class ToolChestPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val category: String,
    val toolMode: ToolMode,
    val colorHex: Long,
    val strokeWidth: Float = 1.6f,
    val tag: String = ""
)

data class ScaleConfig(
    val pointsPerUnit: Double,
    val unit: MeasureUnit,
    val label: String = "1/4\" = 1'-0\"",
    val feetInchesFraction: Boolean = true,
    val isCalibrated: Boolean = false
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

enum class SnapKind { NONE, ENDPOINT, MIDPOINT, WALL_INK, CLOSE_LOOP }

data class SnapResult(
    val point: PdfPoint,
    val kind: SnapKind = SnapKind.NONE
)

data class HighResTile(
    val bitmap: Bitmap,
    val pageIndex: Int,
    val pdfLeft: Float,
    val pdfTop: Float,
    val pdfRight: Float,
    val pdfBottom: Float,
    val zoomKey: Float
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
        val depthValue: Double = 0.0,
        val unit: MeasureUnit,
        val formattedText: String
    ) : BlueprintAnnotation()

    data class PerimeterMeasure(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Perimeter",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFF38BDF8,
        override val strokeWidth: Float = 1.8f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val points: List<PdfPoint>,
        val measureValue: Double,
        val unit: MeasureUnit,
        val formattedText: String
    ) : BlueprintAnnotation()

    data class AngleMeasure(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Angle",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFF38BDF8,
        override val strokeWidth: Float = 1.6f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val leg1: PdfPoint,
        val vertex: PdfPoint,
        val leg2: PdfPoint,
        val angleDeg: Double,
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

    data class TextMarkup(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Text",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFF0F172A,
        override val strokeWidth: Float = 1.0f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val position: PdfPoint,
        val maskRect: PdfRect? = null,
        val text: String,
        val style: RichTextStyle = RichTextStyle()
    ) : BlueprintAnnotation()

    data class StampMarkup(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Stamp",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFFEF4444,
        override val strokeWidth: Float = 2.0f,
        override val opacity: Float = 0.92f,
        override val createdAt: Long = System.currentTimeMillis(),
        val center: PdfPoint,
        val stampTitle: String,
        val subtitle: String
    ) : BlueprintAnnotation()

    data class HighlightPath(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Highlight",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFFFACC15,
        override val strokeWidth: Float = 14f,
        override val opacity: Float = 0.36f,
        override val createdAt: Long = System.currentTimeMillis(),
        val points: List<PdfPoint>
    ) : BlueprintAnnotation()

    data class FreehandPath(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Pen",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFFEF4444,
        override val strokeWidth: Float = 2.0f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val points: List<PdfPoint>
    ) : BlueprintAnnotation()

    data class PhotoCapturePin(
        override val id: String = UUID.randomUUID().toString(),
        override val page: Int,
        override val subject: String = "Site Photo",
        override val status: MarkupStatus = MarkupStatus.OPEN,
        override val colorHex: Long = 0xFF38BDF8,
        override val strokeWidth: Float = 1.5f,
        override val opacity: Float = 1.0f,
        override val createdAt: Long = System.currentTimeMillis(),
        val point: PdfPoint,
        val imagePath: String,
        val caption: String = "Site Capture"
    ) : BlueprintAnnotation()
}

data class OverlayCompareState(
    val enabled: Boolean = false,
    val rev2FileName: String? = null,
    val offsetX: Int = 0,
    val offsetY: Int = 0,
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

data class PendingTextEditor(
    val existingAnnotationId: String? = null,
    val position: PdfPoint,
    val maskRect: PdfRect? = null,
    val initialText: String = "",
    val initialStyle: RichTextStyle = RichTextStyle()
)

data class PendingVolumeDepth(
    val outerPoints: List<PdfPoint>,
    val holes: List<List<PdfPoint>>
)

data class PendingPhotoPin(
    val point: PdfPoint
)
