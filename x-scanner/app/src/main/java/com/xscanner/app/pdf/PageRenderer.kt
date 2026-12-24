package com.xscanner.app.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File

/** Thread-safe wrapper: the platform renderer allows only one open page at a time. */
class PageRenderer(file: File) : Closeable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val pdf = try {
        PdfRenderer(fd)
    } catch (e: Throwable) {
        fd.close()
        throw e
    }
    private var closed = false

    val pageCount: Int = pdf.pageCount

    /** Width divided by height for every page. */
    val ratios: List<Float> = (0 until pageCount).map { i -> pdf.openPage(i).use { it.width.toFloat() / it.height.coerceAtLeast(1) } }

    /** Renders a page [width] pixels wide, reduced if the page is so tall it would not fit in memory. */
    @Synchronized
    fun render(index: Int, width: Int): Bitmap {
        check(!closed) { "Renderer is closed" }
        pdf.openPage(index).use { page ->
            val ratio = page.width.toFloat() / page.height.coerceAtLeast(1)
            val maxPixels = 12_000_000f
            val w = minOf(width.toFloat(), kotlin.math.sqrt(maxPixels * ratio)).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(w, (w / ratio).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bitmap
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        pdf.close()
        fd.close()
    }
}
