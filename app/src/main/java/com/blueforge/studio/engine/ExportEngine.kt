package com.blueforge.studio.engine

import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.MeasureUnit
import com.blueforge.studio.model.ScaleConfig
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ExportEngine {

    fun buildTakeoffCsv(
        fileName: String,
        docScale: ScaleConfig,
        annotations: List<BlueprintAnnotation>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("BlueForge Studio v2.0 - Quantity Takeoff & Markups Report")
        sb.appendLine("Document,${escapeCsv(fileName)}")
        sb.appendLine("Document Scale,${escapeCsv(docScale.label)}")
        sb.appendLine()
        sb.appendLine("Page,Type,Subject,NumericValue,Unit,DisplayValue,Status,Notes")

        for (ann in annotations.sortedBy { it.page }) {
            val p = ann.page + 1
            when (ann) {
                is BlueprintAnnotation.DistanceDim -> sb.appendLine(
                    "$p,Length,${escapeCsv(ann.subject)},${fmt(ann.measureValue)},${ann.unit.symbol},${escapeCsv(ann.formattedText)},${ann.status.label},"
                )
                is BlueprintAnnotation.AreaMeasure -> {
                    val outVal = if (ann.unit == MeasureUnit.MM) ann.measureArea / 1_000_000.0 else ann.measureArea
                    val kind = if (ann.depthValue > 0.0) "Volume" else "Area"
                    val unitSym = if (ann.depthValue > 0.0) ann.unit.volumeSymbol else ann.unit.areaSymbol
                    sb.appendLine(
                        "$p,$kind,${escapeCsv(ann.subject)},${fmt(outVal)},$unitSym,${escapeCsv(ann.formattedText)},${ann.status.label},${escapeCsv("${ann.holes.size} cutout(s)")}"
                    )
                }
                is BlueprintAnnotation.PerimeterMeasure -> sb.appendLine(
                    "$p,Perimeter,${escapeCsv(ann.subject)},${fmt(ann.measureValue)},${ann.unit.symbol},${escapeCsv(ann.formattedText)},${ann.status.label},"
                )
                is BlueprintAnnotation.AngleMeasure -> sb.appendLine(
                    "$p,Angle,${escapeCsv(ann.subject)},${fmt(ann.angleDeg)},deg,${escapeCsv(ann.formattedText)},${ann.status.label},"
                )
                is BlueprintAnnotation.CountPin -> sb.appendLine(
                    "$p,Count,${escapeCsv(ann.groupName)},1,pcs,#${ann.indexNumber},${ann.status.label},"
                )
                is BlueprintAnnotation.TextMarkup -> sb.appendLine(
                    "$p,Text,${escapeCsv(ann.subject)},,,${escapeCsv(ann.text)},${ann.status.label},${ann.style.font.displayName}"
                )
                is BlueprintAnnotation.StampMarkup -> sb.appendLine(
                    "$p,Stamp,${escapeCsv(ann.stampTitle)},,,${escapeCsv(ann.subtitle)},${ann.status.label},"
                )
                is BlueprintAnnotation.RevCloud -> sb.appendLine(
                    "$p,Rev Cloud,${escapeCsv(ann.subject)},,,,${ann.status.label},${escapeCsv(ann.note)}"
                )
                is BlueprintAnnotation.CalloutNote -> sb.appendLine(
                    "$p,Callout,${escapeCsv(ann.subject)},,,${escapeCsv(ann.text)},${ann.status.label},"
                )
                is BlueprintAnnotation.PhotoCapturePin -> sb.appendLine(
                    "$p,Photo Pin,${escapeCsv(ann.subject)},,,${escapeCsv(ann.caption)},${ann.status.label},"
                )
                is BlueprintAnnotation.HighlightPath -> sb.appendLine(
                    "$p,Highlight,${escapeCsv(ann.subject)},,,,${ann.status.label},"
                )
                is BlueprintAnnotation.FreehandPath -> sb.appendLine(
                    "$p,Pen,${escapeCsv(ann.subject)},,,,${ann.status.label},"
                )
            }
        }
        return sb.toString()
    }

    fun writeTakeoffXlsx(
        outputStream: OutputStream,
        fileName: String,
        docScale: ScaleConfig,
        annotations: List<BlueprintAnnotation>
    ) {
        val rows = StringBuilder()
        var r = 1
        fun strCell(col: String, row: Int, text: String): String =
            "<c r=\"$col$row\" t=\"inlineStr\"><is><t>${xmlEsc(text)}</t></is></c>"
        fun numCell(col: String, row: Int, num: Double): String =
            "<c r=\"$col$row\"><v>${String.format(Locale.US, "%.4f", num)}</v></c>"
        fun formulaCell(col: String, row: Int, formula: String): String =
            "<c r=\"$col$row\"><f>${xmlEsc(formula)}</f></c>"

        rows.append("<row r=\"$r\">${strCell("A", r, "BlueForge Studio v2.0 - Takeoff & Markups")}${strCell("B", r, fileName)}${strCell("C", r, "Scale: ${docScale.label}")}</row>")
        r += 2
        rows.append("<row r=\"$r\">${strCell("A", r, "Page")}${strCell("B", r, "Type")}${strCell("C", r, "Subject")}${strCell("D", r, "Quantity")}${strCell("E", r, "Unit")}${strCell("F", r, "Label")}${strCell("G", r, "Status")}</row>")
        val dataStartRow = r + 1
        r++

        for (ann in annotations.sortedBy { it.page }) {
            val pageNum = (ann.page + 1).toDouble()
            val (type, qty, unit, label) = when (ann) {
                is BlueprintAnnotation.DistanceDim -> Quad("Length", ann.measureValue, ann.unit.symbol, ann.formattedText)
                is BlueprintAnnotation.AreaMeasure -> {
                    val v = if (ann.unit == MeasureUnit.MM) ann.measureArea / 1_000_000.0 else ann.measureArea
                    Quad(if (ann.depthValue > 0.0) "Volume" else "Area", v, if (ann.depthValue > 0.0) ann.unit.volumeSymbol else ann.unit.areaSymbol, ann.formattedText)
                }
                is BlueprintAnnotation.PerimeterMeasure -> Quad("Perimeter", ann.measureValue, ann.unit.symbol, ann.formattedText)
                is BlueprintAnnotation.AngleMeasure -> Quad("Angle", ann.angleDeg, "deg", ann.formattedText)
                is BlueprintAnnotation.CountPin -> Quad("Count", 1.0, "pcs", "${ann.groupName} #${ann.indexNumber}")
                is BlueprintAnnotation.TextMarkup -> Quad("Text", 0.0, "", ann.text)
                is BlueprintAnnotation.StampMarkup -> Quad("Stamp", 0.0, "", ann.stampTitle)
                is BlueprintAnnotation.RevCloud -> Quad("Rev Cloud", 0.0, "", ann.note)
                is BlueprintAnnotation.CalloutNote -> Quad("Callout", 0.0, "", ann.text)
                is BlueprintAnnotation.PhotoCapturePin -> Quad("Photo", 1.0, "img", ann.caption)
                is BlueprintAnnotation.HighlightPath -> Quad("Highlight", 0.0, "", "")
                is BlueprintAnnotation.FreehandPath -> Quad("Pen", 0.0, "", "")
            }
            rows.append("<row r=\"$r\">${numCell("A", r, pageNum)}${strCell("B", r, type)}${strCell("C", r, ann.subject)}${numCell("D", r, qty)}${strCell("E", r, unit)}${strCell("F", r, label)}${strCell("G", r, ann.status.label)}</row>")
            r++
        }

        val dataEndRow = (r - 1).coerceAtLeast(dataStartRow)
        r++
        rows.append("<row r=\"$r\">${strCell("B", r, "TOTAL QUANTITY (LIVE FORMULA)")}${formulaCell("D", r, "SUM(D$dataStartRow:D$dataEndRow)")}</row>")

        val sheetXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>$rows</sheetData></worksheet>"

        val contentTypes = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "</Types>"

        val rels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
            "</Relationships>"

        val wb = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<sheets><sheet name=\"Takeoff\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"

        val wbRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
            "</Relationships>"

        ZipOutputStream(outputStream).use { zos ->
            fun entry(path: String, xml: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            entry("[Content_Types].xml", contentTypes)
            entry("_rels/.rels", rels)
            entry("xl/workbook.xml", wb)
            entry("xl/_rels/workbook.xml.rels", wbRels)
            entry("xl/worksheets/sheet1.xml", sheetXml)
        }
    }

    private data class Quad(val a: String, val b: Double, val c: String, val d: String)
    private fun fmt(v: Double): String = String.format(Locale.US, "%.3f", v)

    private fun escapeCsv(value: String): String {
        val clean = value.replace("\"", "\"\"")
        return if (clean.contains(",") || clean.contains("\n") || clean.contains("\"")) "\"$clean\"" else clean
    }

    private fun xmlEsc(value: String): String =
        value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
