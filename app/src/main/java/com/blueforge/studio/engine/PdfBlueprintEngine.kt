package com.blueforge.studio.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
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

    suspend fun renderPrimaryPage(pageIndex: Int, maxDimPx: Int = 2400): RenderedPage? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val renderer = primaryRenderer ?: return@withLock null
                renderFromRenderer(renderer, pageIndex, maxDimPx)
            }
        }

    suspend fun renderComparePage(pageIndex: Int, maxDimPx: Int = 2400): RenderedPage? =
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
            val scale = min(maxDimPx / ptW, maxDimPx / ptH).coerceIn(1f, 4f)
            val bmpW = (ptW * scale).roundToInt().coerceAtLeast(1)
            val bmpH = (ptH * scale).roundToInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            RenderedPage(
                bitmap = bitmap,
                pageIndex = safeIdx,
                pageCount = renderer.pageCount,
                pageWidthPt = ptW,
                pageHeightPt = ptH
            )
        } finally {
            page.close()
        }
    }

    /**
     * Bluebeam-style Red (Rev 1) vs Blue (Rev 2) Overlay Comparison.
     * Matching dark lines -> dark charcoal; Rev 1 only -> red; Rev 2 only -> cyan-blue.
     */
    suspend fun buildOverlayCompareBitmap(
        rev1: Bitmap,
        rev2: Bitmap,
        offsetX: Int,
        offsetY: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        val w = rev1.width
        val h = rev1.height
        val scaledRev2 = if (rev2.width == w && rev2.height == h) {
            rev2
        } else {
            Bitmap.createScaledBitmap(rev2, w, h, true)
        }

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
                } else {
                    255
                }

                // Darkness intensity (0 = white paper, 255 = pure ink)
                val ink1 = 255 - lum1
                val ink2 = 255 - lum2

                out[rowOff + x] = when {
                    ink1 < 22 && ink2 < 22 -> Color.WHITE
                    ink1 >= 22 && ink2 >= 22 -> {
                        // Matching lines stay neutral dark gray/black
                        val v = (255 - ((ink1 + ink2) / 2)).coerceIn(0, 255)
                        Color.rgb(v, v, v)
                    }
                    ink1 > ink2 -> {
                        // Removed / Old (Rev 1 only) -> Vivid Red
                        val g = (255 - ink1).coerceIn(30, 255)
                        Color.rgb(235, g, g)
                    }
                    else -> {
                        // Added / New (Rev 2 only) -> Vivid Blue
                        val r = (255 - ink2).coerceIn(25, 255)
                        Color.rgb(r, (r * 0.85f).toInt().coerceIn(80, 255), 245)
                    }
                }
            }
        }
        Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    suspend fun closeCompare() = withContext(Dispatchers.IO) {
        mutex.withLock { closeCompareLocked() }
    }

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
