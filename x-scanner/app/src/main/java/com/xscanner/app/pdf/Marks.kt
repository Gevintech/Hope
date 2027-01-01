package com.xscanner.app.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

/** Something drawn on a page. Positions are fractions of the page as displayed; sizes are fractions of its width. */
sealed interface Mark {
    val page: Int

    data class Stroke(override val page: Int, val points: List<PointF>, val color: Int, val width: Float, val highlight: Boolean) : Mark
    data class Label(override val page: Int, val text: String, val x: Float, val y: Float, val size: Float, val color: Int) : Mark

    /** Covers an area for good: what is under it is removed from the saved file. */
    data class Hide(override val page: Int, val x1: Float, val y1: Float, val x2: Float, val y2: Float) : Mark {
        val rect get() = RectF(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
    }
}

/** Draws marks both on screen and into the saved file, so the two always match. */
object MarkPainter {
    fun draw(canvas: Canvas, mark: Mark, w: Float, h: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (mark) {
            is Mark.Stroke -> {
                paint.color = mark.color
                if (mark.highlight) paint.alpha = 95
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = mark.width * w
                paint.strokeCap = if (mark.highlight) Paint.Cap.SQUARE else Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                val p = mark.points.map { PointF(it.x * w, it.y * h) }
                val path = Path()
                path.moveTo(p[0].x, p[0].y)
                for (i in 1 until p.size) path.quadTo(p[i - 1].x, p[i - 1].y, (p[i - 1].x + p[i].x) / 2, (p[i - 1].y + p[i].y) / 2)
                path.lineTo(p.last().x + 0.01f, p.last().y)
                canvas.drawPath(path, paint)
            }
            is Mark.Label -> {
                val text = textPaint(mark, w)
                mark.text.split('\n').forEachIndexed { i, line ->
                    canvas.drawText(line, mark.x * w, mark.y * h + text.textSize * (1f + 1.25f * i), text)
                }
            }
            is Mark.Hide -> {
                paint.color = Color.BLACK
                val r = mark.rect
                canvas.drawRect(r.left * w, r.top * h, r.right * w, r.bottom * h, paint)
            }
        }
    }

    /** Area taken by a label, in the same units as [w] and [h]. */
    fun bounds(mark: Mark.Label, w: Float, h: Float): RectF {
        val paint = textPaint(mark, w)
        val lines = mark.text.split('\n')
        val left = mark.x * w
        val top = mark.y * h
        return RectF(left, top, left + lines.maxOf(paint::measureText), top + paint.textSize * 1.25f * lines.size)
    }

    fun overlay(marks: List<Mark>, ratio: Float): Bitmap {
        val w = 1800
        val h = (w / ratio).toInt().coerceIn(1, 4000)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        marks.forEach { draw(canvas, it, w.toFloat(), h.toFloat()) }
        return bitmap
    }

    private fun textPaint(mark: Mark.Label, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = mark.color
        textSize = mark.size * w
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
}
