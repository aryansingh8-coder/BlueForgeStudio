package com.blueforge.studio.engine

import android.content.Context
import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.ForgeFontFamily
import com.blueforge.studio.model.MarkupStatus
import com.blueforge.studio.model.MeasureUnit
import com.blueforge.studio.model.PdfPoint
import com.blueforge.studio.model.PdfRect
import com.blueforge.studio.model.RichTextStyle
import com.blueforge.studio.model.ScaleConfig
import com.blueforge.studio.model.ScaleRegion
import com.blueforge.studio.model.TextAlignMode
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class LoadedProjectMetadata(
    val docScale: ScaleConfig,
    val regions: List<ScaleRegion>,
    val annotations: List<BlueprintAnnotation>
)

object PdfSaverEngine {

    private const val META_KEY = "BlueForgeProjectV2"

    fun init(context: Context) {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    suspend fun saveAnnotatedPdf(
        sourceFile: File,
        outputStream: OutputStream,
        docScale: ScaleConfig,
        regions: List<ScaleRegion>,
        annotations: List<BlueprintAnnotation>
    ) = withContext(Dispatchers.IO) {
        PDDocument.load(sourceFile).use { doc ->
            val byPage = annotations.groupBy { it.page }
            for ((pageIndex, pageAnns) in byPage) {
                if (pageIndex !in 0 until doc.numberOfPages) continue
                val page = doc.getPage(pageIndex)
                val pageH = page.mediaBox.height

                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    for (ann in pageAnns) drawAnnotationToPdf(cs, ann, pageH)
                }

                for (ann in pageAnns) {
                    val scale = when (ann) {
                        is BlueprintAnnotation.DistanceDim -> MeasurementEngine.resolveScaleAt(
                            pageIndex, PdfPoint((ann.p1.x + ann.p2.x) / 2f, (ann.p1.y + ann.p2.y) / 2f), docScale, regions
                        )
                        is BlueprintAnnotation.AreaMeasure -> MeasurementEngine.resolveScaleAt(
                            pageIndex, MeasurementEngine.centroid(ann.points), docScale, regions
                        )
                        is BlueprintAnnotation.PerimeterMeasure -> MeasurementEngine.resolveScaleAt(
                            pageIndex, MeasurementEngine.centroid(ann.points), docScale, regions
                        )
                        else -> docScale
                    }
                    attachPdfAnnotationDict(page, ann, pageH, scale)
                }
            }

            val json = serializeProject(docScale, regions, annotations)
            doc.documentCatalog.cosObject.setString(COSName.getPDFName(META_KEY), json)
            doc.save(outputStream)
        }
    }

    suspend fun loadEmbeddedProject(file: File): LoadedProjectMetadata? = withContext(Dispatchers.IO) {
        runCatching {
            PDDocument.load(file).use { doc ->
                val raw = doc.documentCatalog.cosObject.getString(COSName.getPDFName(META_KEY))
                    ?: return@use null
                deserializeProject(raw)
            }
        }.getOrNull()
    }

    private fun toPdfY(y: Float, pageH: Float): Float = pageH - y

    private fun colorRgb(hex: Long): Triple<Float, Float, Float> {
        val r = ((hex shr 16) and 0xFF) / 255f
        val g = ((hex shr 8) and 0xFF) / 255f
        val b = (hex and 0xFF) / 255f
        return Triple(r, g, b)
    }

    private fun sanitizePdfText(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when {
                ch.code in 32..126 -> sb.append(ch)
                ch == '²' -> sb.append("2")
                ch == '³' -> sb.append("3")
                ch == '°' -> sb.append(" deg")
                else -> sb.append(' ')
            }
        }
        return sb.toString()
    }

    private fun resolvePdfFont(style: RichTextStyle): PDFont {
        val b = style.bold || style.font.defaultBold
        val it = style.italic
        return when (style.font.pdfBase) {
            "TIMES" -> when {
                b && it -> PDType1Font.TIMES_BOLD_ITALIC
                b -> PDType1Font.TIMES_BOLD
                it -> PDType1Font.TIMES_ITALIC
                else -> PDType1Font.TIMES_ROMAN
            }
            "COURIER" -> when {
                b && it -> PDType1Font.COURIER_BOLD_OBLIQUE
                b -> PDType1Font.COURIER_BOLD
                it -> PDType1Font.COURIER_OBLIQUE
                else -> PDType1Font.COURIER
            }
            else -> when {
                b && it -> PDType1Font.HELVETICA_BOLD_OBLIQUE
                b -> PDType1Font.HELVETICA_BOLD
                it -> PDType1Font.HELVETICA_OBLIQUE
                else -> PDType1Font.HELVETICA
            }
        }
    }

    private fun drawAnnotationToPdf(cs: PDPageContentStream, ann: BlueprintAnnotation, pageH: Float) {
        val (r, g, b) = colorRgb(ann.colorHex)
        cs.saveGraphicsState()
        cs.setStrokingColor(r, g, b)
        cs.setNonStrokingColor(r, g, b)
        cs.setLineWidth(ann.strokeWidth.coerceAtLeast(0.75f))

        when (ann) {
            is BlueprintAnnotation.DistanceDim -> {
                if (MeasurementEngine.distancePt(ann.p1, ann.dimStart) > 1.0) {
                    cs.setLineDashPattern(floatArrayOf(3f, 2f), 0f)
                    cs.moveTo(ann.p1.x, toPdfY(ann.p1.y, pageH))
                    cs.lineTo(ann.dimStart.x, toPdfY(ann.dimStart.y, pageH))
                    cs.moveTo(ann.p2.x, toPdfY(ann.p2.y, pageH))
                    cs.lineTo(ann.dimEnd.x, toPdfY(ann.dimEnd.y, pageH))
                    cs.stroke()
                }
                cs.setLineDashPattern(floatArrayOf(), 0f)
                cs.moveTo(ann.dimStart.x, toPdfY(ann.dimStart.y, pageH))
                cs.lineTo(ann.dimEnd.x, toPdfY(ann.dimEnd.y, pageH))
                cs.stroke()

                val midX = (ann.dimStart.x + ann.dimEnd.x) / 2f
                val midY = toPdfY((ann.dimStart.y + ann.dimEnd.y) / 2f, pageH)
                val angleRad = atan2(
                    (toPdfY(ann.dimEnd.y, pageH) - toPdfY(ann.dimStart.y, pageH)).toDouble(),
                    (ann.dimEnd.x - ann.dimStart.x).toDouble()
                )
                val normRad = when {
                    angleRad > PI / 2 -> angleRad - PI
                    angleRad < -PI / 2 -> angleRad + PI
                    else -> angleRad
                }
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 10f)
                cs.setTextMatrix(Matrix.getRotateInstance(normRad, midX, midY + 4f))
                cs.showText(sanitizePdfText(ann.formattedText))
                cs.endText()
            }

            is BlueprintAnnotation.AreaMeasure -> {
                if (ann.points.size >= 3) {
                    val (outer, holes) = MeasurementEngine.orientRingsForNonZeroFill(ann.points, ann.holes)
                    cs.setLineDashPattern(floatArrayOf(4f, 2f), 0f)
                    cs.moveTo(outer[0].x, toPdfY(outer[0].y, pageH))
                    for (i in 1 until outer.size) cs.lineTo(outer[i].x, toPdfY(outer[i].y, pageH))
                    cs.closePath()
                    cs.stroke()

                    for (hole in holes) {
                        cs.moveTo(hole[0].x, toPdfY(hole[0].y, pageH))
                        for (i in 1 until hole.size) cs.lineTo(hole[i].x, toPdfY(hole[i].y, pageH))
                        cs.closePath()
                        cs.stroke()
                    }
                    cs.setLineDashPattern(floatArrayOf(), 0f)
                    val c = MeasurementEngine.centroid(ann.points)
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA_BOLD, 11f)
                    cs.newLineAtOffset(c.x - 18f, toPdfY(c.y, pageH))
                    cs.showText(sanitizePdfText(ann.formattedText))
                    cs.endText()
                }
            }

            is BlueprintAnnotation.PerimeterMeasure -> {
                if (ann.points.size >= 2) {
                    cs.moveTo(ann.points[0].x, toPdfY(ann.points[0].y, pageH))
                    for (i in 1 until ann.points.size) cs.lineTo(ann.points[i].x, toPdfY(ann.points[i].y, pageH))
                    cs.stroke()
                    val last = ann.points.last()
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA_BOLD, 10f)
                    cs.newLineAtOffset(last.x + 4f, toPdfY(last.y, pageH) + 4f)
                    cs.showText(sanitizePdfText(ann.formattedText))
                    cs.endText()
                }
            }

            is BlueprintAnnotation.AngleMeasure -> {
                cs.moveTo(ann.leg1.x, toPdfY(ann.leg1.y, pageH))
                cs.lineTo(ann.vertex.x, toPdfY(ann.vertex.y, pageH))
                cs.lineTo(ann.leg2.x, toPdfY(ann.leg2.y, pageH))
                cs.stroke()
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 10f)
                cs.newLineAtOffset(ann.vertex.x + 8f, toPdfY(ann.vertex.y, pageH) + 6f)
                cs.showText(sanitizePdfText(ann.formattedText))
                cs.endText()
            }

            is BlueprintAnnotation.CountPin -> {
                val cx = ann.point.x
                val cy = toPdfY(ann.point.y, pageH)
                val rad = 7f
                val k = 0.5522848f * rad
                cs.moveTo(cx + rad, cy)
                cs.curveTo(cx + rad, cy + k, cx + k, cy + rad, cx, cy + rad)
                cs.curveTo(cx - k, cy + rad, cx - rad, cy + k, cx - rad, cy)
                cs.curveTo(cx - rad, cy - k, cx - k, cy - rad, cx, cy - rad)
                cs.curveTo(cx + k, cy - rad, cx + rad, cy - k, cx + rad, cy)
                cs.closePath()
                cs.fill()
                cs.setNonStrokingColor(1f, 1f, 1f)
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 8f)
                cs.newLineAtOffset(cx - 3f, cy - 3f)
                cs.showText(ann.indexNumber.toString())
                cs.endText()
            }

            is BlueprintAnnotation.RevCloud -> {
                val left = min(ann.p1.x, ann.p2.x)
                val right = max(ann.p1.x, ann.p2.x)
                val top = min(ann.p1.y, ann.p2.y)
                val bottom = max(ann.p1.y, ann.p2.y)
                drawScallopedCloudPdf(
                    cs,
                    listOf(PdfPoint(left, top), PdfPoint(right, top), PdfPoint(right, bottom), PdfPoint(left, bottom)),
                    pageH
                )
            }

            is BlueprintAnnotation.CalloutNote -> {
                cs.moveTo(ann.anchor.x, toPdfY(ann.anchor.y, pageH))
                cs.lineTo(ann.boxPos.x, toPdfY(ann.boxPos.y, pageH))
                cs.stroke()
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 10f)
                cs.newLineAtOffset(ann.boxPos.x + 4f, toPdfY(ann.boxPos.y, pageH) + 3f)
                cs.showText(sanitizePdfText(ann.text))
                cs.endText()
            }

            is BlueprintAnnotation.TextMarkup -> {
                val st = ann.style
                val pdfFont = resolvePdfFont(st)
                val fs = st.fontSizePt.coerceIn(6f, 72f)
                val lines = ann.text.split("\n")
                val maxLineW = lines.maxOfOrNull { line ->
                    runCatching { pdfFont.getStringWidth(sanitizePdfText(line)) / 1000f * fs }.getOrDefault(line.length * fs * 0.55f)
                } ?: 24f
                val totalH = lines.size * fs * 1.25f

                if (ann.maskRect != null) {
                    val (mr, mg, mb) = colorRgb(st.bgColorHex)
                    cs.setNonStrokingColor(mr, mg, mb)
                    cs.addRect(
                        ann.maskRect.left - 1.5f,
                        toPdfY(ann.maskRect.bottom + 1.5f, pageH),
                        ann.maskRect.width + 3f,
                        ann.maskRect.height + 3f
                    )
                    cs.fill()
                } else if (!st.transparentBg) {
                    val (br, bg, bb) = colorRgb(st.bgColorHex)
                    cs.setNonStrokingColor(br, bg, bb)
                    cs.addRect(
                        ann.position.x - 3f,
                        toPdfY(ann.position.y + totalH + 3f, pageH),
                        maxLineW + 6f,
                        totalH + 6f
                    )
                    cs.fill()
                }

                if (st.showBorder) {
                    val (tr, tg, tb) = colorRgb(st.colorHex)
                    cs.setStrokingColor(tr, tg, tb)
                    cs.setLineWidth(0.9f)
                    cs.addRect(
                        ann.position.x - 3f,
                        toPdfY(ann.position.y + totalH + 3f, pageH),
                        maxLineW + 6f,
                        totalH + 6f
                    )
                    cs.stroke()
                }

                val (tr, tg, tb) = colorRgb(st.colorHex)
                cs.setNonStrokingColor(tr, tg, tb)
                cs.setStrokingColor(tr, tg, tb)
                val rotRad = (-st.rotationDeg * PI / 180.0)

                lines.forEachIndexed { idx, rawLine ->
                    val safeLine = sanitizePdfText(rawLine)
                    val lw = runCatching { pdfFont.getStringWidth(safeLine) / 1000f * fs }.getOrDefault(safeLine.length * fs * 0.55f)
                    val xOff = when (st.align) {
                        TextAlignMode.LEFT -> 0f
                        TextAlignMode.CENTER -> (maxLineW - lw) / 2f
                        TextAlignMode.RIGHT -> maxLineW - lw
                    }
                    val baselineScreenY = ann.position.y + fs * (1.0f + idx * 1.25f)
                    val bx = ann.position.x + xOff
                    val by = toPdfY(baselineScreenY, pageH)

                    cs.beginText()
                    cs.setFont(pdfFont, fs)
                    if (st.rotationDeg != 0f) {
                        cs.setTextMatrix(Matrix.getRotateInstance(rotRad, bx, by))
                    } else {
                        cs.newLineAtOffset(bx, by)
                    }
                    cs.showText(safeLine)
                    cs.endText()

                    if (st.underline && st.rotationDeg == 0f) {
                        cs.setLineWidth(max(0.6f, fs * 0.06f))
                        cs.moveTo(bx, by - fs * 0.14f)
                        cs.lineTo(bx + lw, by - fs * 0.14f)
                        cs.stroke()
                    }
                    if (st.strikethrough && st.rotationDeg == 0f) {
                        cs.setLineWidth(max(0.6f, fs * 0.06f))
                        cs.moveTo(bx, by + fs * 0.30f)
                        cs.lineTo(bx + lw, by + fs * 0.30f)
                        cs.stroke()
                    }
                }
            }

            is BlueprintAnnotation.StampMarkup -> {
                val w = max(92f, ann.stampTitle.length * 8.5f + 22f)
                val h = 34f
                val left = ann.center.x - w / 2f
                val bottomPdfY = toPdfY(ann.center.y + h / 2f, pageH)
                cs.setLineWidth(2f)
                cs.addRect(left, bottomPdfY, w, h)
                cs.stroke()
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 12f)
                cs.newLineAtOffset(left + 10f, bottomPdfY + 18f)
                cs.showText(sanitizePdfText(ann.stampTitle))
                cs.endText()
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 7.5f)
                cs.newLineAtOffset(left + 10f, bottomPdfY + 6f)
                cs.showText(sanitizePdfText(ann.subtitle))
                cs.endText()
            }

            is BlueprintAnnotation.HighlightPath -> {
                if (ann.points.size >= 2) {
                    cs.setLineWidth(ann.strokeWidth * 0.6f)
                    cs.moveTo(ann.points[0].x, toPdfY(ann.points[0].y, pageH))
                    for (i in 1 until ann.points.size) cs.lineTo(ann.points[i].x, toPdfY(ann.points[i].y, pageH))
                    cs.stroke()
                }
            }

            is BlueprintAnnotation.FreehandPath -> {
                if (ann.points.size >= 2) {
                    cs.moveTo(ann.points[0].x, toPdfY(ann.points[0].y, pageH))
                    for (i in 1 until ann.points.size) cs.lineTo(ann.points[i].x, toPdfY(ann.points[i].y, pageH))
                    cs.stroke()
                }
            }

            is BlueprintAnnotation.PhotoCapturePin -> {
                val cx = ann.point.x
                val cy = toPdfY(ann.point.y, pageH)
                cs.addRect(cx - 7f, cy - 6f, 14f, 12f)
                cs.stroke()
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 7f)
                cs.newLineAtOffset(cx - 5f, cy - 2f)
                cs.showText("IMG")
                cs.endText()
            }
        }
        cs.restoreGraphicsState()
    }

    private fun drawScallopedCloudPdf(cs: PDPageContentStream, corners: List<PdfPoint>, pageH: Float) {
        val step = 14f
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % corners.size]
            val dist = hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat()
            val count = max(2, (dist / step).toInt())
            val dx = (b.x - a.x) / count
            val dy = (b.y - a.y) / count
            val seg = max(1f, hypot(dx.toDouble(), dy.toDouble()).toFloat())
            val nx = dy / seg * (step * 0.45f)
            val ny = -dx / seg * (step * 0.45f)
            for (k in 0 until count) {
                val sx = a.x + dx * k
                val sy = a.y + dy * k
                val ex = a.x + dx * (k + 1)
                val ey = a.y + dy * (k + 1)
                cs.moveTo(sx, toPdfY(sy, pageH))
                cs.curveTo(
                    sx + dx * 0.25f + nx, toPdfY(sy + dy * 0.25f + ny, pageH),
                    sx + dx * 0.75f + nx, toPdfY(sy + dy * 0.75f + ny, pageH),
                    ex, toPdfY(ey, pageH)
                )
                cs.stroke()
            }
        }
    }

    private fun attachPdfAnnotationDict(page: PDPage, ann: BlueprintAnnotation, pageH: Float, scale: ScaleConfig) {
        val dict = COSDictionary()
        dict.setItem(COSName.TYPE, COSName.ANNOT)
        dict.setString(COSName.getPDFName("Subj"), ann.subject)

        val unitPerPt = (1.0 / scale.pointsPerUnit).toFloat()
        val precisionDenom = if (scale.unit == MeasureUnit.MM) 1 else 100
        val areaFactor = if (scale.unit == MeasureUnit.MM) 1e-6f else 1f
        val areaUnitStr = scale.unit.areaSymbol

        fun buildMeasureDict(): COSDictionary {
            val m = COSDictionary()
            m.setItem(COSName.TYPE, COSName.getPDFName("Measure"))
            m.setItem(COSName.SUBTYPE, COSName.getPDFName("RL"))
            m.setString(COSName.getPDFName("R"), "1 pt = $unitPerPt ${scale.unit.symbol}")
            val xEntry = COSDictionary().apply {
                setItem(COSName.getPDFName("C"), COSFloat(unitPerPt))
                setString(COSName.getPDFName("U"), scale.unit.symbol)
            }
            m.setItem(COSName.getPDFName("X"), COSArray().apply { add(xEntry) })
            val dEntry = COSDictionary().apply {
                setItem(COSName.getPDFName("C"), COSFloat(1f))
                setItem(COSName.getPDFName("D"), COSInteger.get(precisionDenom.toLong()))
                setString(COSName.getPDFName("U"), scale.unit.symbol)
            }
            m.setItem(COSName.getPDFName("D"), COSArray().apply { add(dEntry) })
            val aEntry = COSDictionary().apply {
                setItem(COSName.getPDFName("C"), COSFloat(areaFactor))
                setItem(COSName.getPDFName("D"), COSInteger.get(100L))
                setString(COSName.getPDFName("U"), areaUnitStr)
            }
            m.setItem(COSName.getPDFName("A"), COSArray().apply { add(aEntry) })
            return m
        }

        when (ann) {
            is BlueprintAnnotation.DistanceDim -> {
                dict.setItem(COSName.SUBTYPE, COSName.getPDFName("Line"))
                dict.setItem(COSName.getPDFName("IT"), COSName.getPDFName("LineDimension"))
                dict.setString(COSName.CONTENTS, ann.formattedText)
                dict.setItem(COSName.RECT, boundingRect(listOf(ann.p1, ann.p2, ann.dimStart, ann.dimEnd), pageH))
                dict.setItem(COSName.getPDFName("L"), COSArray().apply {
                    add(COSFloat(ann.dimStart.x))
                    add(COSFloat(toPdfY(ann.dimStart.y, pageH)))
                    add(COSFloat(ann.dimEnd.x))
                    add(COSFloat(toPdfY(ann.dimEnd.y, pageH)))
                })
                dict.setItem(COSName.getPDFName("Measure"), buildMeasureDict())
            }
            is BlueprintAnnotation.AreaMeasure -> {
                dict.setItem(COSName.SUBTYPE, COSName.getPDFName("Polygon"))
                dict.setItem(COSName.getPDFName("IT"), COSName.getPDFName("PolygonDimension"))
                dict.setString(COSName.CONTENTS, ann.formattedText)
                dict.setItem(COSName.RECT, boundingRect(ann.points, pageH))
                val verts = COSArray()
                ann.points.forEach { p ->
                    verts.add(COSFloat(p.x))
                    verts.add(COSFloat(toPdfY(p.y, pageH)))
                }
                dict.setItem(COSName.getPDFName("Vertices"), verts)
                dict.setItem(COSName.getPDFName("Measure"), buildMeasureDict())
            }
            is BlueprintAnnotation.PerimeterMeasure -> {
                dict.setItem(COSName.SUBTYPE, COSName.getPDFName("PolyLine"))
                dict.setItem(COSName.getPDFName("IT"), COSName.getPDFName("PolyLineDimension"))
                dict.setString(COSName.CONTENTS, ann.formattedText)
                dict.setItem(COSName.RECT, boundingRect(ann.points, pageH))
                val verts = COSArray()
                ann.points.forEach { p ->
                    verts.add(COSFloat(p.x))
                    verts.add(COSFloat(toPdfY(p.y, pageH)))
                }
                dict.setItem(COSName.getPDFName("Vertices"), verts)
                dict.setItem(COSName.getPDFName("Measure"), buildMeasureDict())
            }
            else -> return
        }
        dict.setInt(COSName.F, 4)
        runCatching { page.annotations.add(PDAnnotation.createAnnotation(dict)) }
    }

    private fun boundingRect(pts: List<PdfPoint>, pageH: Float): COSArray {
        val minX = pts.minOf { it.x } - 4f
        val maxX = pts.maxOf { it.x } + 4f
        val minY = pts.minOf { toPdfY(it.y, pageH) } - 4f
        val maxY = pts.maxOf { toPdfY(it.y, pageH) } + 4f
        return COSArray().apply {
            add(COSFloat(minX)); add(COSFloat(minY)); add(COSFloat(maxX)); add(COSFloat(maxY))
        }
    }

    private fun serializeProject(docScale: ScaleConfig, regions: List<ScaleRegion>, annotations: List<BlueprintAnnotation>): String {
        val root = JSONObject()
        root.put("scale", JSONObject().apply {
            put("ppu", docScale.pointsPerUnit)
            put("unit", docScale.unit.name)
            put("label", docScale.label)
            put("frac", docScale.feetInchesFraction)
            put("cal", docScale.isCalibrated)
        })
        val regArr = JSONArray()
        for (r in regions) {
            regArr.put(JSONObject().apply {
                put("id", r.id); put("page", r.page); put("x", r.x); put("y", r.y)
                put("w", r.width); put("h", r.height); put("name", r.name)
                put("ppu", r.scale.pointsPerUnit); put("unit", r.scale.unit.name)
                put("label", r.scale.label); put("frac", r.scale.feetInchesFraction)
            })
        }
        root.put("regions", regArr)

        val annArr = JSONArray()
        for (a in annotations) {
            val o = JSONObject().apply {
                put("id", a.id); put("page", a.page); put("subject", a.subject)
                put("status", a.status.name); put("color", a.colorHex)
                put("sw", a.strokeWidth); put("op", a.opacity); put("ts", a.createdAt)
            }
            when (a) {
                is BlueprintAnnotation.DistanceDim -> {
                    o.put("type", "dist"); o.put("p1", ptToJson(a.p1)); o.put("p2", ptToJson(a.p2))
                    o.put("ds", ptToJson(a.dimStart)); o.put("de", ptToJson(a.dimEnd))
                    o.put("val", a.measureValue); o.put("unit", a.unit.name); o.put("txt", a.formattedText)
                }
                is BlueprintAnnotation.AreaMeasure -> {
                    o.put("type", "area"); o.put("pts", ptsToJson(a.points))
                    val hArr = JSONArray(); a.holes.forEach { hArr.put(ptsToJson(it)) }; o.put("holes", hArr)
                    o.put("edges", a.showEdgeLengths); o.put("hatch", a.hatchEnabled)
                    o.put("val", a.measureArea); o.put("depth", a.depthValue)
                    o.put("unit", a.unit.name); o.put("txt", a.formattedText)
                }
                is BlueprintAnnotation.PerimeterMeasure -> {
                    o.put("type", "perim"); o.put("pts", ptsToJson(a.points))
                    o.put("val", a.measureValue); o.put("unit", a.unit.name); o.put("txt", a.formattedText)
                }
                is BlueprintAnnotation.AngleMeasure -> {
                    o.put("type", "angle"); o.put("l1", ptToJson(a.leg1)); o.put("v", ptToJson(a.vertex))
                    o.put("l2", ptToJson(a.leg2)); o.put("deg", a.angleDeg); o.put("txt", a.formattedText)
                }
                is BlueprintAnnotation.CountPin -> {
                    o.put("type", "count"); o.put("pt", ptToJson(a.point))
                    o.put("grp", a.groupName); o.put("idx", a.indexNumber)
                }
                is BlueprintAnnotation.RevCloud -> {
                    o.put("type", "cloud"); o.put("p1", ptToJson(a.p1)); o.put("p2", ptToJson(a.p2)); o.put("note", a.note)
                }
                is BlueprintAnnotation.CalloutNote -> {
                    o.put("type", "callout"); o.put("a", ptToJson(a.anchor)); o.put("b", ptToJson(a.boxPos)); o.put("txt", a.text)
                }
                is BlueprintAnnotation.TextMarkup -> {
                    o.put("type", "text"); o.put("pos", ptToJson(a.position)); o.put("txt", a.text)
                    a.maskRect?.let { mr ->
                        o.put("mask", JSONObject().apply {
                            put("l", mr.left); put("t", mr.top); put("r", mr.right); put("b", mr.bottom)
                        })
                    }
                    o.put("st", JSONObject().apply {
                        put("font", a.style.font.name); put("fs", a.style.fontSizePt)
                        put("b", a.style.bold); put("i", a.style.italic)
                        put("u", a.style.underline); put("s", a.style.strikethrough)
                        put("c", a.style.colorHex); put("bg", a.style.bgColorHex)
                        put("tbg", a.style.transparentBg); put("brd", a.style.showBorder)
                        put("al", a.style.align.name); put("rot", a.style.rotationDeg)
                    })
                }
                is BlueprintAnnotation.StampMarkup -> {
                    o.put("type", "stamp"); o.put("c", ptToJson(a.center))
                    o.put("title", a.stampTitle); o.put("sub", a.subtitle)
                }
                is BlueprintAnnotation.HighlightPath -> {
                    o.put("type", "hl"); o.put("pts", ptsToJson(a.points))
                }
                is BlueprintAnnotation.FreehandPath -> {
                    o.put("type", "pen"); o.put("pts", ptsToJson(a.points))
                }
                is BlueprintAnnotation.PhotoCapturePin -> {
                    o.put("type", "photo"); o.put("pt", ptToJson(a.point))
                    o.put("img", a.imagePath); o.put("cap", a.caption)
                }
            }
            annArr.put(o)
        }
        root.put("annotations", annArr)
        return root.toString()
    }

    private fun deserializeProject(raw: String): LoadedProjectMetadata {
        val root = JSONObject(raw)
        val sObj = root.getJSONObject("scale")
        val docScale = ScaleConfig(
            pointsPerUnit = sObj.getDouble("ppu"),
            unit = MeasureUnit.valueOf(sObj.getString("unit")),
            label = sObj.optString("label", "Custom"),
            feetInchesFraction = sObj.optBoolean("frac", false),
            isCalibrated = sObj.optBoolean("cal", true)
        )
        val regions = mutableListOf<ScaleRegion>()
        val regArr = root.optJSONArray("regions") ?: JSONArray()
        for (i in 0 until regArr.length()) {
            val r = regArr.getJSONObject(i)
            regions.add(
                ScaleRegion(
                    id = r.getString("id"), page = r.getInt("page"),
                    x = r.getDouble("x").toFloat(), y = r.getDouble("y").toFloat(),
                    width = r.getDouble("w").toFloat(), height = r.getDouble("h").toFloat(),
                    name = r.optString("name", "Viewport"),
                    scale = ScaleConfig(
                        r.getDouble("ppu"), MeasureUnit.valueOf(r.getString("unit")),
                        r.optString("label", "Custom"), r.optBoolean("frac", false), true
                    )
                )
            )
        }

        val annotations = mutableListOf<BlueprintAnnotation>()
        val annArr = root.optJSONArray("annotations") ?: JSONArray()
        for (i in 0 until annArr.length()) {
            val o = annArr.getJSONObject(i)
            val id = o.getString("id")
            val page = o.getInt("page")
            val subject = o.optString("subject", "Markup")
            val status = runCatching { MarkupStatus.valueOf(o.getString("status")) }.getOrDefault(MarkupStatus.OPEN)
            val color = o.optLong("color", 0xFFEF4444)
            val sw = o.optDouble("sw", 1.6).toFloat()
            val op = o.optDouble("op", 1.0).toFloat()
            val ts = o.optLong("ts", System.currentTimeMillis())

            when (o.getString("type")) {
                "dist" -> annotations.add(
                    BlueprintAnnotation.DistanceDim(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("p1")), jsonToPt(o.getJSONObject("p2")),
                        jsonToPt(o.getJSONObject("ds")), jsonToPt(o.getJSONObject("de")),
                        o.getDouble("val"), MeasureUnit.valueOf(o.getString("unit")), o.getString("txt")
                    )
                )
                "area" -> {
                    val holes = mutableListOf<List<PdfPoint>>()
                    val hArr = o.optJSONArray("holes") ?: JSONArray()
                    for (h in 0 until hArr.length()) holes.add(jsonToPts(hArr.getJSONArray(h)))
                    annotations.add(
                        BlueprintAnnotation.AreaMeasure(
                            id, page, subject, status, color, sw, op, ts,
                            jsonToPts(o.getJSONArray("pts")), holes,
                            o.optBoolean("edges", true), o.optBoolean("hatch", true),
                            o.getDouble("val"), o.optDouble("depth", 0.0),
                            MeasureUnit.valueOf(o.getString("unit")), o.getString("txt")
                        )
                    )
                }
                "perim" -> annotations.add(
                    BlueprintAnnotation.PerimeterMeasure(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPts(o.getJSONArray("pts")), o.getDouble("val"),
                        MeasureUnit.valueOf(o.getString("unit")), o.getString("txt")
                    )
                )
                "angle" -> annotations.add(
                    BlueprintAnnotation.AngleMeasure(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("l1")), jsonToPt(o.getJSONObject("v")),
                        jsonToPt(o.getJSONObject("l2")), o.getDouble("deg"), o.getString("txt")
                    )
                )
                "count" -> annotations.add(
                    BlueprintAnnotation.CountPin(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("pt")), o.optString("grp", "Fixture"), o.optInt("idx", 1)
                    )
                )
                "cloud" -> annotations.add(
                    BlueprintAnnotation.RevCloud(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("p1")), jsonToPt(o.getJSONObject("p2")), o.optString("note", "")
                    )
                )
                "callout" -> annotations.add(
                    BlueprintAnnotation.CalloutNote(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("a")), jsonToPt(o.getJSONObject("b")), o.optString("txt", "")
                    )
                )
                "text" -> {
                    val mObj = o.optJSONObject("mask")
                    val mask = mObj?.let {
                        PdfRect(it.getDouble("l").toFloat(), it.getDouble("t").toFloat(), it.getDouble("r").toFloat(), it.getDouble("b").toFloat())
                    }
                    val stObj = o.optJSONObject("st")
                    val style = if (stObj != null) {
                        RichTextStyle(
                            font = runCatching { ForgeFontFamily.valueOf(stObj.getString("font")) }.getOrDefault(ForgeFontFamily.ARCHITECT_SANS),
                            fontSizePt = stObj.optDouble("fs", 12.0).toFloat(),
                            bold = stObj.optBoolean("b", false),
                            italic = stObj.optBoolean("i", false),
                            underline = stObj.optBoolean("u", false),
                            strikethrough = stObj.optBoolean("s", false),
                            colorHex = stObj.optLong("c", 0xFF0F172A),
                            bgColorHex = stObj.optLong("bg", 0xFFFFFFFF),
                            transparentBg = stObj.optBoolean("tbg", false),
                            showBorder = stObj.optBoolean("brd", false),
                            align = runCatching { TextAlignMode.valueOf(stObj.optString("al", "LEFT")) }.getOrDefault(TextAlignMode.LEFT),
                            rotationDeg = stObj.optDouble("rot", 0.0).toFloat()
                        )
                    } else RichTextStyle()
                    annotations.add(
                        BlueprintAnnotation.TextMarkup(
                            id, page, subject, status, color, sw, op, ts,
                            jsonToPt(o.getJSONObject("pos")), mask, o.optString("txt", ""), style
                        )
                    )
                }
                "stamp" -> annotations.add(
                    BlueprintAnnotation.StampMarkup(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("c")), o.optString("title", "APPROVED"), o.optString("sub", "")
                    )
                )
                "hl" -> annotations.add(
                    BlueprintAnnotation.HighlightPath(
                        id, page, subject, status, color, sw, op, ts, jsonToPts(o.getJSONArray("pts"))
                    )
                )
                "pen" -> annotations.add(
                    BlueprintAnnotation.FreehandPath(
                        id, page, subject, status, color, sw, op, ts, jsonToPts(o.getJSONArray("pts"))
                    )
                )
                "photo" -> annotations.add(
                    BlueprintAnnotation.PhotoCapturePin(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("pt")), o.optString("img", ""), o.optString("cap", "Site Photo")
                    )
                )
            }
        }
        return LoadedProjectMetadata(docScale, regions, annotations)
    }

    private fun ptToJson(p: PdfPoint) = JSONObject().apply { put("x", p.x); put("y", p.y) }
    private fun jsonToPt(o: JSONObject) = PdfPoint(o.getDouble("x").toFloat(), o.getDouble("y").toFloat())
    private fun ptsToJson(pts: List<PdfPoint>) = JSONArray().apply { pts.forEach { put(ptToJson(it)) } }
    private fun jsonToPts(arr: JSONArray): List<PdfPoint> = List(arr.length()) { jsonToPt(arr.getJSONObject(it)) }
}
