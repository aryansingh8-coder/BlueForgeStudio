package com.blueforge.studio.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.blueforge.studio.model.DetectedPdfText
import com.blueforge.studio.model.HighResTile
import com.blueforge.studio.model.PdfLayerItem
import com.blueforge.studio.model.PdfRect
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class RenderedPage(
    val bitmap: Bitmap,
    val pageIndex: Int,
    val pageCount: Int,
    val pageWidthPt: Float,
    val pageHeightPt: Float
)

class PdfBlueprintEngine {

    private val mutex = Mutex()
    private var primaryPfd: ParcelFileDescriptor? = null
    private var primaryRenderer: PdfRenderer? = null
    private var comparePfd: ParcelFileDescriptor? = null
    private var compareRenderer: PdfRenderer? = null

    suspend fun openPrimary(file: File): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            closePrimaryLocked()
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            primaryPfd = pfd
            primaryRenderer = renderer
            renderer.pageCount
        }
    }

    suspend fun openCompare(file: File): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeCompareLocked()
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            comparePfd = pfd
            compareRenderer = renderer
            renderer.pageCount
        }
    }

    suspend fun renderPrimaryPage(pageIndex: Int, maxDimPx: Int = 2200): RenderedPage? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val renderer = primaryRenderer ?: return@withLock null
                renderFromRenderer(renderer, pageIndex, maxDimPx)
            }
        }

    /**
     * ZERO-BLUR DYNAMIC HIGH-RES VIEWPORT TILE RENDERER:
     * Uses PdfRenderer native vector Matrix transform to render only the zoomed viewport
     * slice at full native pixel resolution (up to 1600px). Crisp even at 40x zoom!
     */
    suspend fun renderViewportTile(
        pageIndex: Int,
        pdfLeft: Float,
        pdfTop: Float,
        pdfRight: Float,
        pdfBottom: Float,
        targetW: Int,
        targetH: Int,
        zoomKey: Float
    ): HighResTile? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val renderer = primaryRenderer ?: return@withLock null
            if (renderer.pageCount <= 0) return@withLock null
            val safeIdx = pageIndex.coerceIn(0, renderer.pageCount - 1)
            val page = renderer.openPage(safeIdx)
            try {
                val pw = page.width.toFloat().coerceAtLeast(1f)
                val ph = page.height.toFloat().coerceAtLeast(1f)
                val l = pdfLeft.coerceIn(0f, pw - 1f)
                val t = pdfTop.coerceIn(0f, ph - 1f)
                val r = pdfRight.coerceIn(l + 1f, pw)
                val b = pdfBottom.coerceIn(t + 1f, ph)

                val visW = r - l
                val visH = b - t
                val maxSide = 1600f
                val reqScale = min(targetW.coerceIn(320, 1600) / visW, targetH.coerceIn(320, 1600) / visH)
                val clampedScale = min(reqScale, min(maxSide / visW, maxSide / visH)).coerceIn(0.5f, 80f)

                val bmpW = (visW * clampedScale).roundToInt().coerceIn(64, 1600)
                val bmpH = (visH * clampedScale).roundToInt().coerceIn(64, 1600)

                val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)

                val matrix = Matrix().apply {
                    setTranslate(-l, -t)
                    postScale(bmpW / visW, bmpH / visH)
                }
                page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                HighResTile(bitmap, safeIdx, l, t, r, b, zoomKey)
            } finally {
                page.close()
            }
        }
    }

    suspend fun renderThumbnail(pageIndex: Int, maxDimPx: Int = 220): Bitmap? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val renderer = primaryRenderer ?: return@withLock null
                renderFromRenderer(renderer, pageIndex, maxDimPx)?.bitmap
            }
        }

    suspend fun renderComparePage(pageIndex: Int, maxDimPx: Int = 2200): RenderedPage? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val renderer = compareRenderer ?: return@withLock null
                val safeIndex = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                renderFromRenderer(renderer, safeIndex, maxDimPx)
            }
        }

    private fun renderFromRenderer(renderer: PdfRenderer, pageIndex: Int, maxDimPx: Int): RenderedPage? {
        if (renderer.pageCount <= 0) return null
        val safeIdx = pageIndex.coerceIn(0, renderer.pageCount - 1)
        val page = renderer.openPage(safeIdx)
        return try {
            val ptW = page.width.toFloat().coerceAtLeast(1f)
            val ptH = page.height.toFloat().coerceAtLeast(1f)
            val scale = min(maxDimPx / ptW, maxDimPx / ptH).coerceIn(0.5f, 4f)
            val bmpW = (ptW * scale).roundToInt().coerceAtLeast(1)
            val bmpH = (ptH * scale).roundToInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            RenderedPage(bitmap, safeIdx, renderer.pageCount, ptW, ptH)
        } finally {
            page.close()
        }
    }

    suspend fun extractPageTextBlocks(file: File, pageIndex: Int): List<DetectedPdfText> =
        withContext(Dispatchers.IO) {
            runCatching {
                PDDocument.load(file).use { doc ->
                    if (pageIndex !in 0 until doc.numberOfPages) return@use emptyList()
                    val blocks = ArrayList<DetectedPdfText>()
                    val stripper = object : PDFTextStripper() {
                        override fun writeString(text: String, textPositions: List<TextPosition>) {
                            val trimmed = text.trim()
                            if (trimmed.isEmpty() || textPositions.isEmpty()) return

                            val clusters = ArrayList<ArrayList<TextPosition>>()
                            var current = ArrayList<TextPosition>()
                            for (tp in textPositions) {
                                if (current.isNotEmpty()) {
                                    val prev = current.last()
                                    val gap = tp.xDirAdj - (prev.xDirAdj + prev.widthDirAdj)
                                    val maxSpace = max(prev.fontSizeInPt * 1.4f, 10f)
                                    if (gap > maxSpace || abs(tp.yDirAdj - prev.yDirAdj) > max(prev.heightDir, 6f)) {
                                        clusters.add(current)
                                        current = ArrayList()
                                    }
                                }
                                current.add(tp)
                            }
                            if (current.isNotEmpty()) clusters.add(current)

                            for (cluster in clusters) {
                                val str = cluster.joinToString("") { it.unicode }.trim()
                                if (str.isEmpty()) continue
                                val minX = cluster.minOf { it.xDirAdj }
                                val maxX = cluster.maxOf { it.xDirAdj + it.widthDirAdj }
                                val maxH = cluster.maxOf { max(it.heightDir, it.fontSizeInPt * 0.85f) }.coerceAtLeast(6f)
                                val baseY = cluster.map { it.yDirAdj }.average().toFloat()
                                val fs = cluster.map { it.fontSizeInPt }.average().toFloat().coerceIn(5f, 72f)
                                blocks.add(
                                    DetectedPdfText(
                                        id = UUID.randomUUID().toString(),
                                        page = pageIndex,
                                        rect = PdfRect(
                                            left = (minX - 1.5f).coerceAtLeast(0f),
                                            top = (baseY - maxH * 1.05f).coerceAtLeast(0f),
                                            right = maxX + 1.5f,
                                            bottom = baseY + maxH * 0.25f
                                        ),
                                        fontSizePt = fs,
                                        text = str
                                    )
                                )
                            }
                        }
                    }
                    stripper.sortByPosition = true
                    stripper.startPage = pageIndex + 1
                    stripper.endPage = pageIndex + 1
                    stripper.getText(doc)
                    blocks
                }
            }.getOrDefault(emptyList())
        }

    suspend fun readPdfLayers(file: File): List<PdfLayerItem> = withContext(Dispatchers.IO) {
        runCatching {
            PDDocument.load(file).use { doc ->
                val oc = doc.documentCatalog.ocProperties ?: return@use emptyList()
                oc.optionalContentGroups
                    .filter { !it.name.isNullOrBlank() }
                    .distinctBy { it.name }
                    .map { group -> PdfLayerItem(group.name, oc.isGroupEnabled(group)) }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun applyPdfLayers(sourceFile: File, targetFile: File, layers: List<PdfLayerItem>): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val map = layers.associate { it.name to it.enabled }
                PDDocument.load(sourceFile).use { doc ->
                    val oc = doc.documentCatalog.ocProperties ?: return@use false
                    for (group in oc.optionalContentGroups) {
                        val desired = map[group.name]
                        if (desired != null) oc.setGroupEnabled(group, desired)
                    }
                    doc.save(targetFile)
                    true
                }
            }.getOrDefault(false)
        }

    suspend fun buildOverlayCompareBitmap(
        rev1: Bitmap,
        rev2: Bitmap,
        offsetX: Int,
        offsetY: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        val w = rev1.width
        val h = rev1.height
        val scaledRev2 = if (rev2.width == w && rev2.height == h) rev2 else Bitmap.createScaledBitmap(rev2, w, h, true)

        val p1 = IntArray(w * h)
        val p2 = IntArray(w * h)
        rev1.getPixels(p1, 0, w, 0, 0, w, h)
        scaledRev2.getPixels(p2, 0, w, 0, 0, w, h)
        if (scaledRev2 !== rev2) scaledRev2.recycle()

        val out = IntArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * w
            val y2 = y - offsetY
            val validY2 = y2 in 0 until h
            val rowOff2 = y2 * w
            for (x in 0 until w) {
                val c1 = p1[rowOff + x]
                val lum1 = (((c1 shr 16) and 0xFF) * 77 + ((c1 shr 8) and 0xFF) * 150 + (c1 and 0xFF) * 29) shr 8

                val x2 = x - offsetX
                val lum2 = if (validY2 && x2 in 0 until w) {
                    val c2 = p2[rowOff2 + x2]
                    (((c2 shr 16) and 0xFF) * 77 + ((c2 shr 8) and 0xFF) * 150 + (c2 and 0xFF) * 29) shr 8
                } else 255

                val ink1 = 255 - lum1
                val ink2 = 255 - lum2

                out[rowOff + x] = when {
                    ink1 < 22 && ink2 < 22 -> Color.WHITE
                    ink1 >= 22 && ink2 >= 22 -> {
                        val v = (255 - ((ink1 + ink2) / 2)).coerceIn(0, 255)
                        Color.rgb(v, v, v)
                    }
                    ink1 > ink2 -> {
                        val g = (255 - ink1).coerceIn(30, 255)
                        Color.rgb(235, g, g)
                    }
                    else -> {
                        val r = (255 - ink2).coerceIn(25, 255)
                        Color.rgb(r, (r * 0.85f).toInt().coerceIn(80, 255), 245)
                    }
                }
            }
        }
        Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    suspend fun closeCompare() = withContext(Dispatchers.IO) { mutex.withLock { closeCompareLocked() } }
    suspend fun closeAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            closePrimaryLocked()
            closeCompareLocked()
        }
    }

    private fun closePrimaryLocked() {
        runCatching { primaryRenderer?.close() }
        runCatching { primaryPfd?.close() }
        primaryRenderer = null
        primaryPfd = null
    }

    private fun closeCompareLocked() {
        runCatching { compareRenderer?.close() }
        runCatching { comparePfd?.close() }
        compareRenderer = null
        comparePfd = null
    }
}
