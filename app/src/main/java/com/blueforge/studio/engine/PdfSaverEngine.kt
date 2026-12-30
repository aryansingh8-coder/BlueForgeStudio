package com.blueforge.studio.engine

import android.content.Context
import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.MarkupStatus
import com.blueforge.studio.model.MeasureUnit
import com.blueforge.studio.model.PdfPoint
import com.blueforge.studio.model.ScaleConfig
import com.blueforge.studio.model.ScaleRegion
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class LoadedProjectMetadata(
    val docScale: ScaleConfig,
    val regions: List<ScaleRegion>,
    val annotations: List<BlueprintAnnotation>
)

object PdfSaverEngine {

    private const val META_KEY = "BlueForgeProjectV1"

    fun init(context: Context) {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    /**
     * Save PDF with:
     * 1. Crisp vector graphics for all measurements & markups
     * 2. Standard ISO 32000-1 /Measure dictionaries so Bluebeam Revu Desktop reads scales & values
     * 3. Embedded editable project metadata for lossless reopening in BlueForge Studio
     */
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

                // Draw crisp visible vector graphics onto page
                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    for (ann in pageAnns) {
                        drawAnnotationToPdf(cs, ann, pageH)
                    }
                }

                // Attach ISO 32000-1 /Measure annotation dictionaries for Bluebeam/Acrobat compatibility
                for (ann in pageAnns) {
                    val scale = when (ann) {
                        is BlueprintAnnotation.DistanceDim -> MeasurementEngine.resolveScaleAt(
                            pageIndex,
                            PdfPoint((ann.p1.x + ann.p2.x) / 2f, (ann.p1.y + ann.p2.y) / 2f),
                            docScale,
                            regions
                        )
                        is BlueprintAnnotation.AreaMeasure -> MeasurementEngine.resolveScaleAt(
                            pageIndex,
                            MeasurementEngine.centroid(ann.points),
                            docScale,
                            regions
                        )
                        is BlueprintAnnotation.PerimeterMeasure -> MeasurementEngine.resolveScaleAt(
                            pageIndex,
                            MeasurementEngine.centroid(ann.points),
                            docScale,
                            regions
                        )
                        else -> docScale
                    }
                    attachPdfAnnotationDict(page, ann, pageH, scale)
                }
            }

            // Store full editable JSON metadata in PDF catalog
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
                ch == '°' -> sb.append(" deg")
                else -> sb.append(' ')
            }
        }
        return sb.toString()
    }

    private fun drawAnnotationToPdf(cs: PDPageContentStream, ann: BlueprintAnnotation, pageH: Float) {
        val (r, g, b) = colorRgb(ann.colorHex)
        cs.saveGraphicsState()
        cs.setStrokingColor(r, g, b)
        cs.setNonStrokingColor(r, g, b)
        cs.setLineWidth(ann.strokeWidth.coerceAtLeast(0.75f))

        when (ann) {
            is BlueprintAnnotation.DistanceDim -> {
                // Extension lines
                cs.setLineDashPattern(floatArrayOf(3f, 2f), 0f)
                cs.moveTo(ann.p1.x, toPdfY(ann.p1.y, pageH))
                cs.lineTo(ann.dimStart.x, toPdfY(ann.dimStart.y, pageH))
                cs.moveTo(ann.p2.x, toPdfY(ann.p2.y, pageH))
                cs.lineTo(ann.dimEnd.x, toPdfY(ann.dimEnd.y, pageH))
                cs.stroke()

                // Main dimension line
                cs.setLineDashPattern(floatArrayOf(), 0f)
                cs.moveTo(ann.dimStart.x, toPdfY(ann.dimStart.y, pageH))
                cs.lineTo(ann.dimEnd.x, toPdfY(ann.dimEnd.y, pageH))
                cs.stroke()

                // Label rotated upright along dimension line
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
                val matrix = Matrix.getRotateInstance(normRad, midX, midY + 4f)
                cs.setTextMatrix(matrix)
                cs.showText(sanitizePdfText(ann.formattedText))
                cs.endText()
            }

            is BlueprintAnnotation.AreaMeasure -> {
                if (ann.points.size >= 3) {
                    val (outer, holes) = MeasurementEngine.orientRingsForNonZeroFill(ann.points, ann.holes)
                    cs.setLineDashPattern(floatArrayOf(4f, 2f), 0f)
                    cs.moveTo(outer[0].x, toPdfY(outer[0].y, pageH))
                    for (i in 1 until outer.size) {
                        cs.lineTo(outer[i].x, toPdfY(outer[i].y, pageH))
                    }
                    cs.closePath()
                    cs.stroke()

                    for (hole in holes) {
                        cs.moveTo(hole[0].x, toPdfY(hole[0].y, pageH))
                        for (i in 1 until hole.size) {
                            cs.lineTo(hole[i].x, toPdfY(hole[i].y, pageH))
                        }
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
                    for (i in 1 until ann.points.size) {
                        cs.lineTo(ann.points[i].x, toPdfY(ann.points[i].y, pageH))
                    }
                    cs.stroke()
                    val last = ann.points.last()
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA_BOLD, 10f)
                    cs.newLineAtOffset(last.x + 4f, toPdfY(last.y, pageH) + 4f)
                    cs.showText(sanitizePdfText(ann.formattedText))
                    cs.endText()
                }
            }

            is BlueprintAnnotation.CountPin -> {
                val cx = ann.point.x
                val cy = toPdfY(ann.point.y, pageH)
                val rad = 7f
                // Approximate circle via 4 cubic curves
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
                val rectPts = listOf(
                    PdfPoint(left, top),
                    PdfPoint(right, top),
                    PdfPoint(right, bottom),
                    PdfPoint(left, bottom)
                )
                drawScallopedCloudPdf(cs, rectPts, pageH)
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

            is BlueprintAnnotation.FreehandPath -> {
                if (ann.points.size >= 2) {
                    cs.moveTo(ann.points[0].x, toPdfY(ann.points[0].y, pageH))
                    for (i in 1 until ann.points.size) {
                        cs.lineTo(ann.points[i].x, toPdfY(ann.points[i].y, pageH))
                    }
                    cs.stroke()
                }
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
            val nx = dy / max(1f, hypot(dx.toDouble(), dy.toDouble()).toFloat()) * (step * 0.45f)
            val ny = -dx / max(1f, hypot(dx.toDouble(), dy.toDouble()).toFloat()) * (step * 0.45f)
            for (k in 0 until count) {
                val sx = a.x + dx * k
                val sy = a.y + dy * k
                val ex = a.x + dx * (k + 1)
                val ey = a.y + dy * (k + 1)
                val cx1 = sx + dx * 0.25f + nx
                val cy1 = sy + dy * 0.25f + ny
                val cx2 = sx + dx * 0.75f + nx
                val cy2 = sy + dy * 0.75f + ny
                cs.moveTo(sx, toPdfY(sy, pageH))
                cs.curveTo(cx1, toPdfY(cy1, pageH), cx2, toPdfY(cy2, pageH), ex, toPdfY(ey, pageH))
                cs.stroke()
            }
        }
    }

    /**
     * Write ISO 32000-1 Section 12.9 /Measure dictionary onto measurement annotations
     * so Bluebeam Revu Desktop and Adobe Acrobat read scale, units, and values natively.
     */
    private fun attachPdfAnnotationDict(
        page: PDPage,
        ann: BlueprintAnnotation,
        pageH: Float,
        scale: ScaleConfig
    ) {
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
                val rect = boundingRect(listOf(ann.p1, ann.p2, ann.dimStart, ann.dimEnd), pageH)
                dict.setItem(COSName.RECT, rect)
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
                for (p in ann.points) {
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
                for (p in ann.points) {
                    verts.add(COSFloat(p.x))
                    verts.add(COSFloat(toPdfY(p.y, pageH)))
                }
                dict.setItem(COSName.getPDFName("Vertices"), verts)
                dict.setItem(COSName.getPDFName("Measure"), buildMeasureDict())
            }
            else -> return
        }

        // Hidden flag (2) on interactive annot so vector graphics aren't doubled while Bluebeam still reads /Measure
        dict.setInt(COSName.F, 4)
        runCatching {
            val pdAnnot = PDAnnotation.createAnnotation(dict)
            page.annotations.add(pdAnnot)
        }
    }

    private fun boundingRect(pts: List<PdfPoint>, pageH: Float): COSArray {
        val minX = pts.minOf { it.x } - 4f
        val maxX = pts.maxOf { it.x } + 4f
        val minY = pts.minOf { toPdfY(it.y, pageH) } - 4f
        val maxY = pts.maxOf { toPdfY(it.y, pageH) } + 4f
        return COSArray().apply {
            add(COSFloat(minX))
            add(COSFloat(minY))
            add(COSFloat(maxX))
            add(COSFloat(maxY))
        }
    }

    // ── Lossless JSON serialization for BlueForge Studio project state ──

    private fun serializeProject(
        docScale: ScaleConfig,
        regions: List<ScaleRegion>,
        annotations: List<BlueprintAnnotation>
    ): String {
        val root = JSONObject()
        root.put("scale", JSONObject().apply {
            put("ppu", docScale.pointsPerUnit)
            put("unit", docScale.unit.name)
            put("label", docScale.label)
            put("frac", docScale.feetInchesFraction)
        })

        val regArr = JSONArray()
        for (r in regions) {
            regArr.put(JSONObject().apply {
                put("id", r.id)
                put("page", r.page)
                put("x", r.x)
                put("y", r.y)
                put("w", r.width)
                put("h", r.height)
                put("name", r.name)
                put("ppu", r.scale.pointsPerUnit)
                put("unit", r.scale.unit.name)
                put("label", r.scale.label)
                put("frac", r.scale.feetInchesFraction)
            })
        }
        root.put("regions", regArr)

        val annArr = JSONArray()
        for (a in annotations) {
            val o = JSONObject().apply {
                put("id", a.id)
                put("page", a.page)
                put("subject", a.subject)
                put("status", a.status.name)
                put("color", a.colorHex)
                put("sw", a.strokeWidth)
                put("op", a.opacity)
                put("ts", a.createdAt)
            }
            when (a) {
                is BlueprintAnnotation.DistanceDim -> {
                    o.put("type", "dist")
                    o.put("p1", ptToJson(a.p1))
                    o.put("p2", ptToJson(a.p2))
                    o.put("ds", ptToJson(a.dimStart))
                    o.put("de", ptToJson(a.dimEnd))
                    o.put("val", a.measureValue)
                    o.put("unit", a.unit.name)
                    o.put("txt", a.formattedText)
                }
                is BlueprintAnnotation.AreaMeasure -> {
                    o.put("type", "area")
                    o.put("pts", ptsToJson(a.points))
                    val hArr = JSONArray()
                    a.holes.forEach { hArr.put(ptsToJson(it)) }
                    o.put("holes", hArr)
                    o.put("edges", a.showEdgeLengths)
                    o.put("hatch", a.hatchEnabled)
                    o.put("val", a.measureArea)
                    o.put("unit", a.unit.name)
                    o.put("txt", a.formattedText)
                }
                is BlueprintAnnotation.PerimeterMeasure -> {
                    o.put("type", "perim")
                    o.put("pts", ptsToJson(a.points))
                    o.put("val", a.measureValue)
                    o.put("unit", a.unit.name)
                    o.put("txt", a.formattedText)
                }
                is BlueprintAnnotation.CountPin -> {
                    o.put("type", "count")
                    o.put("pt", ptToJson(a.point))
                    o.put("grp", a.groupName)
                    o.put("idx", a.indexNumber)
                }
                is BlueprintAnnotation.RevCloud -> {
                    o.put("type", "cloud")
                    o.put("p1", ptToJson(a.p1))
                    o.put("p2", ptToJson(a.p2))
                    o.put("note", a.note)
                }
                is BlueprintAnnotation.CalloutNote -> {
                    o.put("type", "callout")
                    o.put("a", ptToJson(a.anchor))
                    o.put("b", ptToJson(a.boxPos))
                    o.put("txt", a.text)
                }
                is BlueprintAnnotation.FreehandPath -> {
                    o.put("type", "pen")
                    o.put("pts", ptsToJson(a.points))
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
            feetInchesFraction = sObj.optBoolean("frac", false)
        )

        val regions = mutableListOf<ScaleRegion>()
        val regArr = root.optJSONArray("regions") ?: JSONArray()
        for (i in 0 until regArr.length()) {
            val r = regArr.getJSONObject(i)
            regions.add(
                ScaleRegion(
                    id = r.getString("id"),
                    page = r.getInt("page"),
                    x = r.getDouble("x").toFloat(),
                    y = r.getDouble("y").toFloat(),
                    width = r.getDouble("w").toFloat(),
                    height = r.getDouble("h").toFloat(),
                    name = r.optString("name", "Viewport"),
                    scale = ScaleConfig(
                        pointsPerUnit = r.getDouble("ppu"),
                        unit = MeasureUnit.valueOf(r.getString("unit")),
                        label = r.optString("label", "Custom"),
                        feetInchesFraction = r.optBoolean("frac", false)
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
                        jsonToPt(o.getJSONObject("p1")),
                        jsonToPt(o.getJSONObject("p2")),
                        jsonToPt(o.getJSONObject("ds")),
                        jsonToPt(o.getJSONObject("de")),
                        o.getDouble("val"),
                        MeasureUnit.valueOf(o.getString("unit")),
                        o.getString("txt")
                    )
                )
                "area" -> {
                    val holes = mutableListOf<List<PdfPoint>>()
                    val hArr = o.optJSONArray("holes") ?: JSONArray()
                    for (h in 0 until hArr.length()) holes.add(jsonToPts(hArr.getJSONArray(h)))
                    annotations.add(
                        BlueprintAnnotation.AreaMeasure(
                            id, page, subject, status, color, sw, op, ts,
                            jsonToPts(o.getJSONArray("pts")),
                            holes,
                            o.optBoolean("edges", true),
                            o.optBoolean("hatch", true),
                            o.getDouble("val"),
                            MeasureUnit.valueOf(o.getString("unit")),
                            o.getString("txt")
                        )
                    )
                }
                "perim" -> annotations.add(
                    BlueprintAnnotation.PerimeterMeasure(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPts(o.getJSONArray("pts")),
                        o.getDouble("val"),
                        MeasureUnit.valueOf(o.getString("unit")),
                        o.getString("txt")
                    )
                )
                "count" -> annotations.add(
                    BlueprintAnnotation.CountPin(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("pt")),
                        o.optString("grp", "Fixture"),
                        o.optInt("idx", 1)
                    )
                )
                "cloud" -> annotations.add(
                    BlueprintAnnotation.RevCloud(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("p1")),
                        jsonToPt(o.getJSONObject("p2")),
                        o.optString("note", "")
                    )
                )
                "callout" -> annotations.add(
                    BlueprintAnnotation.CalloutNote(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPt(o.getJSONObject("a")),
                        jsonToPt(o.getJSONObject("b")),
                        o.optString("txt", "")
                    )
                )
                "pen" -> annotations.add(
                    BlueprintAnnotation.FreehandPath(
                        id, page, subject, status, color, sw, op, ts,
                        jsonToPts(o.getJSONArray("pts"))
                    )
                )
            }
        }
        return LoadedProjectMetadata(docScale, regions, annotations)
    }

    private fun ptToJson(p: PdfPoint) = JSONObject().apply {
        put("x", p.x)
        put("y", p.y)
    }

    private fun jsonToPt(o: JSONObject) = PdfPoint(
        o.getDouble("x").toFloat(),
        o.getDouble("y").toFloat()
    )

    private fun ptsToJson(pts: List<PdfPoint>) = JSONArray().apply {
        pts.forEach { put(ptToJson(it)) }
    }

    private fun jsonToPts(arr: JSONArray): List<PdfPoint> = List(arr.length()) {
        jsonToPt(arr.getJSONObject(it))
    }
}
