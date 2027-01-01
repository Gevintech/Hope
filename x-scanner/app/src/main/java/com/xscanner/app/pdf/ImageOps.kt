package com.xscanner.app.pdf

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Filter(val label: String) { MAGIC("Magic color"), GRAY("Grayscale"), BW("Black & white") }

object ImageOps {
    /** Reads a picture upright, no larger than [maxSide]. */
    fun decode(resolver: ContentResolver, uri: Uri, maxSide: Int): Bitmap {
        fun open() = resolver.openInputStream(uri) ?: throw UserError("That picture couldn't be opened.")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) throw UserError("That file isn't a picture this phone can read.")
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val raw = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: throw UserError("That picture couldn't be opened.")
        val exif = runCatching { open().use { ExifInterface(it) } }.getOrNull()
        val k = min(1f, maxSide.toFloat() / max(raw.width, raw.height))
        val m = Matrix().apply {
            postScale(k, k)
            if (exif?.isFlipped == true) postScale(-1f, 1f)
            postRotate((exif?.rotationDegrees ?: 0).toFloat())
        }
        return if (m.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    }

    /** Transparent areas turn white: JPEG would otherwise make them black. */
    fun saveJpeg(bitmap: Bitmap, file: File, quality: Int = 88) {
        val flat = if (!bitmap.hasAlpha()) bitmap else Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(android.graphics.Color.WHITE)
            Canvas(it).drawBitmap(bitmap, 0f, 0f, null)
        }
        file.outputStream().use { flat.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    }

    /** Straightens the quadrilateral [c] (top left, top right, bottom right, bottom left, in pixels). */
    fun warp(src: Bitmap, c: List<PointF>): Bitmap {
        fun d(a: PointF, b: PointF) = hypot(a.x - b.x, a.y - b.y)
        val w = max(d(c[0], c[1]), d(c[3], c[2])).coerceAtLeast(16f)
        val h = max(d(c[0], c[3]), d(c[1], c[2])).coerceAtLeast(16f)
        val out = Bitmap.createBitmap(w.roundToInt(), h.roundToInt(), Bitmap.Config.ARGB_8888)
        val m = Matrix()
        val ok = m.setPolyToPoly(
            floatArrayOf(c[0].x, c[0].y, c[1].x, c[1].y, c[2].x, c[2].y, c[3].x, c[3].y), 0,
            floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, 4,
        )
        if (!ok) throw UserError("Those corners don't form a page. Adjust them and try again.")
        out.eraseColor(android.graphics.Color.WHITE)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    /** Cuts the same share off every side. */
    fun trim(b: Bitmap, share: Float): Bitmap {
        val x = (b.width * share).toInt()
        val y = (b.height * share).toInt()
        return Bitmap.createBitmap(b, x, y, b.width - 2 * x, b.height - 2 * y)
    }

    /** Cuts a book spread down the middle. A tall photo was taken with the top of the phone to the left. */
    fun splitSpread(photo: Bitmap): List<Bitmap> {
        val b = if (photo.width >= photo.height) photo
        else Bitmap.createBitmap(photo, 0, 0, photo.width, photo.height, Matrix().apply { postRotate(-90f) }, true)
        val half = b.width / 2
        return listOf(Bitmap.createBitmap(b, 0, 0, half, b.height), Bitmap.createBitmap(b, half, 0, b.width - half, b.height))
    }

    fun filter(src: Bitmap, f: Filter) = flattened(src) { r, g, b ->
        val y = luma(r, g, b)
        when (f) {
            Filter.MAGIC -> rgb(stretch(r), stretch(g), stretch(b))
            Filter.GRAY -> stretch(y).let { rgb(it, it, it) }
            Filter.BW -> if (y < 175) BLACK else WHITE
        }
    }

    /** Erases coloured pen ink (blue, red, green) and the soft halo around it. Black print is kept. */
    fun removeInk(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val out = flattened(src) { r, g, b -> rgb(stretch(r), stretch(g), stretch(b)) }
        val px = IntArray(w * h).also { out.getPixels(it, 0, w, 0, 0, w, h) }
        val ink = BooleanArray(w * h) {
            val p = px[it]
            val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
            max(r, max(g, b)) - min(r, min(g, b)) > 55
        }
        val radius = max(1, w / 800)
        for (y in 0 until h) for (x in 0 until w) {
            if (!ink[y * w + x]) continue
            for (yy in max(0, y - radius)..min(h - 1, y + radius)) for (xx in max(0, x - radius)..min(w - 1, x + radius)) {
                val i = yy * w + xx
                // Halo pixels are lighter than print, so solid black next to the ink survives.
                if (ink[i] || luma(px[i] shr 16 and 255, px[i] shr 8 and 255, px[i] and 255) > 90) px[i] = WHITE
            }
        }
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    /** Whitens faint marks behind the text. Anything as dark as normal print is kept. */
    fun removeFaintMarks(src: Bitmap) = flattened(src) { r, g, b ->
        val y = luma(r, g, b)
        // Fade out between 110 and 150 instead of cutting, which keeps letter edges smooth.
        val t = ((y - 110) / 40f).coerceIn(0f, 1f)
        fun mix(v: Int) = (v + (255 - v) * t).toInt()
        rgb(mix(r), mix(g), mix(b))
    }

    /**
     * Applies [op] to each pixel after dividing out uneven lighting. The paper's brightness is
     * estimated on a small copy as a local maximum followed by a blur.
     */
    private inline fun flattened(src: Bitmap, op: (Int, Int, Int) -> Int): Bitmap {
        val w = src.width
        val h = src.height
        val sw = 64
        val sh = max(1, (64f * h / w).roundToInt()).coerceAtMost(256)
        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
        val s = IntArray(sw * sh).also { small.getPixels(it, 0, sw, 0, 0, sw, sh) }
        val bg = Array(3) { c -> blur(localMax(IntArray(s.size) { s[it] shr (16 - 8 * c) and 255 }, sw, sh), sw, sh) }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val row = IntArray(w)
        for (y in 0 until h) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            val fy = (y + 0.5f) * sh / h - 0.5f
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = min(y0 + 1, sh - 1)
            val ty = (fy - y0).coerceIn(0f, 1f)
            for (x in 0 until w) {
                val fx = (x + 0.5f) * sw / w - 0.5f
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = min(x0 + 1, sw - 1)
                val tx = (fx - x0).coerceIn(0f, 1f)
                val p = row[x]
                row[x] = op(
                    min(255, ((p shr 16 and 255) * 255 / light(bg[0], sw, x0, x1, tx, y0, y1, ty)).toInt()),
                    min(255, ((p shr 8 and 255) * 255 / light(bg[1], sw, x0, x1, tx, y0, y1, ty)).toInt()),
                    min(255, ((p and 255) * 255 / light(bg[2], sw, x0, x1, tx, y0, y1, ty)).toInt()),
                )
            }
            out.setPixels(row, 0, w, 0, y, w, 1)
        }
        return out
    }

    /** Paper brightness at a point, interpolated from the small copy. */
    private fun light(a: IntArray, w: Int, x0: Int, x1: Int, tx: Float, y0: Int, y1: Int, ty: Float): Float {
        val top = a[y0 * w + x0] * (1 - tx) + a[y0 * w + x1] * tx
        val bottom = a[y1 * w + x0] * (1 - tx) + a[y1 * w + x1] * tx
        // A dark area is a dark object, not a shadow: don't blow it out.
        return max(90f, top * (1 - ty) + bottom * ty)
    }

    private fun localMax(a: IntArray, w: Int, h: Int) = window(a, w, h, 3) { values, n -> var m = 0; for (i in 0 until n) m = max(m, values[i]); m }
    private fun blur(a: IntArray, w: Int, h: Int) = window(a, w, h, 3) { values, n -> var t = 0; for (i in 0 until n) t += values[i]; t / n }

    private inline fun window(a: IntArray, w: Int, h: Int, r: Int, reduce: (IntArray, Int) -> Int): IntArray {
        val values = IntArray((2 * r + 1) * (2 * r + 1))
        return IntArray(a.size) { i ->
            var n = 0
            for (y in max(0, i / w - r)..min(h - 1, i / w + r)) for (x in max(0, i % w - r)..min(w - 1, i % w + r)) values[n++] = a[y * w + x]
            reduce(values, n)
        }
    }

    private const val WHITE = -0x1
    private const val BLACK = -0x1000000
    private fun rgb(r: Int, g: Int, b: Int) = BLACK or (r shl 16) or (g shl 8) or b
    private fun luma(r: Int, g: Int, b: Int) = (r * 299 + g * 587 + b * 114) / 1000
    private fun stretch(v: Int) = ((v - 25) * 255 / 205).coerceIn(0, 255)
}
