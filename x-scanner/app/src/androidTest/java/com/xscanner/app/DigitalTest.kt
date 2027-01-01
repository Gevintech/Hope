package com.xscanner.app

import android.graphics.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.xscanner.app.pdf.Digital
import com.xscanner.app.pdf.ImageOps
import com.xscanner.app.pdf.PageRenderer
import com.xscanner.app.pdf.PageSize
import com.xscanner.app.pdf.PdfOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random

/** A page photographed badly on purpose: grey, unevenly lit, tilted, soft and noisy. */
@RunWith(AndroidJUnit4::class)
class DigitalTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "digital").apply { mkdirs() }

    private fun scanOf(name: String, draw: Canvas.() -> Unit): File {
        val page = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        Canvas(page).draw()
        val soft = Bitmap.createScaledBitmap(page, 1000, 1414, true)
        val bad = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(205, 200, 190)) }
        Canvas(bad).apply {
            drawBitmap(soft, Matrix().apply { setScale(1.24f, 1.24f); postRotate(1.2f, 620f, 877f) }, Paint(Paint.FILTER_BITMAP_FLAG))
            drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 1240f, 1754f, Color.rgb(235, 230, 220), Color.rgb(165, 160, 150), Shader.TileMode.CLAMP); xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY) })
        }
        val px = IntArray(1240 * 1754).also { bad.getPixels(it, 0, 1240, 0, 0, 1240, 1754) }
        val random = Random(1)
        for (i in px.indices) {
            val n = random.nextInt(17) - 8
            fun c(shift: Int) = ((px[i] shr shift and 255) + n).coerceIn(0, 255)
            px[i] = Color.rgb(c(16), c(8), c(0))
        }
        bad.setPixels(px, 0, 1240, 0, 0, 1240, 1754)
        val jpeg = File(dir, "$name.jpg")
        ImageOps.saveJpeg(bad, jpeg, 80)
        return File(dir, "$name.pdf").also { PdfOps.fromImages(listOf(jpeg), PageSize.A4, it) }
    }

    private fun Canvas.photo(r: Rect) {
        val random = Random(5)
        drawRect(r, Paint().apply { shader = LinearGradient(0f, r.top.toFloat(), 0f, r.bottom.toFloat(), Color.rgb(60, 120, 200), Color.rgb(40, 110, 50), Shader.TileMode.CLAMP) })
        save(); clipRect(r)
        repeat(90) { drawCircle(r.left + random.nextFloat() * r.width(), r.top + random.nextFloat() * r.height(), 10f + random.nextInt(35), Paint(1).apply { color = Color.rgb(random.nextInt(255), random.nextInt(255), random.nextInt(255)) }) }
        restore()
    }

    private val body = listOf(
        "The library opens every weekday morning at nine and closes at six in the evening.",
        "Members may borrow up to twelve books for three weeks, and renew them twice.",
        "Please return damaged items to the front desk, where staff will repair them.",
        "Late returns cost 25 cents a day. Invoice 2047 was paid on 14 March 2025.",
    )
    private fun type(size: Float, face: Typeface, c: Int = Color.BLACK) = Paint(1).apply { textSize = size; typeface = face; color = c }

    @Test fun printBecomesTextAndPicturesStay() {
        val serif = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        val scan = scanOf("mixed") {
            drawText("Annual Library Report", 110f, 190f, type(62f, Typeface.DEFAULT_BOLD))
            body.forEachIndexed { i, s -> drawText(s, 110f, 290f + i * 44, type(28f, serif)) }
            photo(Rect(110, 480, 700, 880))
            drawText("Our reading room", 740f, 540f, type(30f, Typeface.DEFAULT, Color.rgb(180, 30, 30)))
            drawText("after the repairs", 740f, 585f, type(30f, Typeface.DEFAULT, Color.rgb(180, 30, 30)))
            drawRect(110f, 960f, 1130f, 1020f, Paint().apply { color = Color.rgb(20, 90, 190) })
            drawText("Month", 130f, 1002f, type(30f, Typeface.DEFAULT_BOLD, Color.WHITE)); drawText("Visitors", 700f, 1002f, type(30f, Typeface.DEFAULT_BOLD, Color.WHITE))
            listOf("January" to "1,204", "February" to "1,377", "March" to "1,518").forEachIndexed { i, (a, b) ->
                drawText(a, 130f, 1070f + i * 56, type(28f, Typeface.DEFAULT)); drawText(b, 700f, 1070f + i * 56, type(28f, Typeface.DEFAULT))
                drawLine(110f, 1086f + i * 56, 1130f, 1086f + i * 56, Paint().apply { color = Color.DKGRAY; strokeWidth = 2f })
            }
            val pen = Paint(1).apply { color = Color.rgb(20, 40, 150); style = Paint.Style.STROKE; strokeWidth = 5f }
            drawPath(Path().apply { moveTo(700f, 1420f); cubicTo(760f, 1300f, 790f, 1500f, 830f, 1390f); cubicTo(860f, 1320f, 880f, 1480f, 930f, 1400f); cubicTo(980f, 1330f, 960f, 1470f, 1080f, 1380f) }, pen)
            drawText("Signature of the head librarian", 640f, 1500f, type(24f, serif))
        }
        val out = File(dir, "mixed-digital.pdf")
        val words = Digital(context.assets).convert(scan, out) { _, _ -> }
        val text = PDDocument.load(out).use { PDFTextStripper().apply { sortByPosition = true }.getText(it) }
        android.util.Log.i("DigitalTest", "$words words, ${scan.length()} -> ${out.length()}\n$text")
        assertTrue("$words words", words > 70)
        for (s in listOf("Annual Library Report", "Members may borrow up to twelve books", "Invoice 2047", "14 March 2025", "Our reading room", "Visitors", "1,377")) assertTrue("missing: $s", s in text)

        PageRenderer(out).use { r ->
            assertEquals(1, r.pageCount)
            val b = r.render(0, 1240)
            fun dark(x: IntRange, y: IntRange) = y.sumOf { yy -> x.count { xx -> b.getPixel(xx, yy).let { Color.red(it) + Color.green(it) + Color.blue(it) } < 600 } }
            assertEquals("margins are pure white", 0, dark(5..60, 300..1700))
            assertTrue("the signature stays", dark(700..1080, 1300..1470) > 1500)
            assertTrue("the photo stays", dark(130..680, 500..860) > 150_000)
        }
    }

    @Test fun scribblesAreNotTurnedIntoWords() {
        val scan = scanOf("scribble") {
            val random = Random(3)
            repeat(8) { row -> drawPath(Path().apply { moveTo(120f, 300f + row * 120); repeat(14) { i -> quadTo(140f + i * 65, 220f + row * 120 + random.nextInt(150), 185f + i * 65, 280f + row * 120 + random.nextInt(60)) } }, Paint(1).apply { style = Paint.Style.STROKE; strokeWidth = 5f; color = Color.BLACK }) }
        }
        val words = Digital(context.assets).convert(scan, File(dir, "scribble-digital.pdf")) { _, _ -> }
        assertTrue("$words words from scribbles", words <= 1)
    }
}
