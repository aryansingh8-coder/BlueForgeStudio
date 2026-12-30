package com.blueforge.studio.engine

import com.blueforge.studio.model.BlueprintAnnotation
import com.blueforge.studio.model.MeasureUnit
import com.blueforge.studio.model.ScaleConfig
import java.util.Locale

object ExportEngine {

    fun buildTakeoffCsv(
        fileName: String,
        docScale: ScaleConfig,
        annotations: List<BlueprintAnnotation>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("BlueForge Studio - Quantity Takeoff & Markups Report")
        sb.appendLine("Document,${escapeCsv(fileName)}")
        sb.appendLine("Document Scale,${escapeCsv(docScale.label)}")
        sb.appendLine()

        // Summary Totals
        sb.appendLine("SUMMARY TOTALS")
        sb.appendLine("Category,Count,Total Measurement")

        val dists = annotations.filterIsInstance<BlueprintAnnotation.DistanceDim>()
        if (dists.isNotEmpty()) {
            val unit = dists.first().unit
            val total = dists.filter { it.unit == unit }.sumOf { it.measureValue }
            sb.appendLine("Length Dimensions,${dists.size},${escapeCsv(MeasurementEngine.formatLength(total, unit, docScale.feetInchesFraction))}")
        }

        val areas = annotations.filterIsInstance<BlueprintAnnotation.AreaMeasure>()
        if (areas.isNotEmpty()) {
            val unit = areas.first().unit
            val total = areas.filter { it.unit == unit }.sumOf { it.measureArea }
            sb.appendLine("Areas (Net of Cutouts),${areas.size},${escapeCsv(MeasurementEngine.formatArea(total, unit))}")
        }

        val perims = annotations.filterIsInstance<BlueprintAnnotation.PerimeterMeasure>()
        if (perims.isNotEmpty()) {
            val unit = perims.first().unit
            val total = perims.filter { it.unit == unit }.sumOf { it.measureValue }
            sb.appendLine("Perimeters,${perims.size},${escapeCsv(MeasurementEngine.formatLength(total, unit, docScale.feetInchesFraction))}")
        }

        val counts = annotations.filterIsInstance<BlueprintAnnotation.CountPin>()
        counts.groupBy { it.groupName }.forEach { (grp, list) ->
            sb.appendLine("Count: ${escapeCsv(grp)},${list.size},${list.size} pcs")
        }

        sb.appendLine()
        sb.appendLine("ITEMIZED MARKUPS LIST")
        sb.appendLine("Page,Type,Subject,Value,Unit,Status,Notes")

        for (ann in annotations.sortedBy { it.page }) {
            val pageNum = ann.page + 1
            when (ann) {
                is BlueprintAnnotation.DistanceDim -> sb.appendLine(
                    "$pageNum,Dimension,${escapeCsv(ann.subject)},${String.format(Locale.US, "%.3f", ann.measureValue)},${ann.unit.symbol},${ann.status.label},${escapeCsv(ann.formattedText)}"
                )
                is BlueprintAnnotation.AreaMeasure -> {
                    val outVal = if (ann.unit == MeasureUnit.MM) ann.measureArea / 1_000_000.0 else ann.measureArea
                    sb.appendLine(
                        "$pageNum,Area,${escapeCsv(ann.subject)},${String.format(Locale.US, "%.3f", outVal)},${ann.unit.areaSymbol},${ann.status.label},${escapeCsv("${ann.holes.size} cutout(s)")}"
                    )
                }
                is BlueprintAnnotation.PerimeterMeasure -> sb.appendLine(
                    "$pageNum,Perimeter,${escapeCsv(ann.subject)},${String.format(Locale.US, "%.3f", ann.measureValue)},${ann.unit.symbol},${ann.status.label},${escapeCsv(ann.formattedText)}"
                )
                is BlueprintAnnotation.CountPin -> sb.appendLine(
                    "$pageNum,Count,${escapeCsv(ann.groupName)},1,pcs,${ann.status.label},#${ann.indexNumber}"
                )
                is BlueprintAnnotation.RevCloud -> sb.appendLine(
                    "$pageNum,Rev Cloud,${escapeCsv(ann.subject)},,,${ann.status.label},${escapeCsv(ann.note)}"
                )
                is BlueprintAnnotation.CalloutNote -> sb.appendLine(
                    "$pageNum,Callout,${escapeCsv(ann.subject)},,,${ann.status.label},${escapeCsv(ann.text)}"
                )
                is BlueprintAnnotation.FreehandPath -> sb.appendLine(
                    "$pageNum,Pen,${escapeCsv(ann.subject)},,,${ann.status.label},"
                )
            }
        }
        return sb.toString()
    }

    private fun escapeCsv(value: String): String {
        val clean = value.replace("\"", "\"\"")
        return if (clean.contains(",") || clean.contains("\n") || clean.contains("\"")) {
            "\"$clean\""
        } else clean
    }
}
