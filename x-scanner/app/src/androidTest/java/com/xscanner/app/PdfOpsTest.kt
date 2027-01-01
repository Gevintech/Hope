package com.xscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.xscanner.app.pdf.Filter
import com.xscanner.app.pdf.ImageOps
import com.xscanner.app.pdf.Mark
import com.xscanner.app.pdf.Ocr
import com.xscanner.app.pdf.PageEdit
import com.xscanner.app.pdf.PageRenderer
import com.xscanner.app.pdf.PageSize
import com.xscanner.app.pdf.PdfOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Each test makes real PDFs and looks at them through the phone's own renderer. */
@RunWith(AndroidJUnit4::class)
class PdfOpsTest {
    private lateinit var dir: File
    private var n = 0

    @Before fun setUp() {
        dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "test").apply { deleteRecursively(); mkdirs() }
    }

    private fun file(ext: String = "pdf") = File(dir, "${n++}.$ext")

    /** A page of one colour with its top-left quarter white, so turning it is visible. */
    private fun jpeg(color: Int, w: Int = 600, h: Int = 800) = file("jpg").also { f ->
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        Canvas(b).drawRect(0f, 0f, w / 2f, h / 2f, Paint().apply { this.color = Color.WHITE })
        ImageOps.saveJpeg(b, f, 95)
    }

    private fun pdf(vararg colors: Int) = file().also { PdfOps.fromImages(colors.map { c -> jpeg(c) }, PageSize.AUTO, it) }

    private fun Bitmap.at(x: Float, y: Float) = getPixel((x * (width - 1)).toInt(), (y * (height - 1)).toInt())
    private fun near(expected: Int, actual: Int) = assertTrue("expected #%08X, got #%08X".format(expected, actual),
        listOf(16, 8, 0).all { kotlin.math.abs((expected shr it and 255) - (actual shr it and 255)) < 40 })
    private fun File.page(i: Int) = PageRenderer(this).use { it.render(i, 300) }

    @Test fun imagesBecomePages() {
        val out = pdf(Color.RED, Color.BLUE)
        assertEquals(2, PdfOps.pageCountOrNull(out))
        near(Color.WHITE, out.page(0).at(.1f, .1f))
        near(Color.RED, out.page(0).at(.9f, .9f))
        near(Color.BLUE, out.page(1).at(.9f, .9f))
    }

    @Test fun lockNeedsPassword() {
        val source = pdf(Color.RED)
        val locked = file().also { PdfOps.lock(source, "pässword 1", it) }
        assertNull(PdfOps.pageCountOrNull(locked))
        assertFalse(PdfOps.unlock(locked, "wrong", file()))
        val open = file()
        assertTrue(PdfOps.unlock(locked, "pässword 1", open))
        near(Color.RED, open.page(0).at(.9f, .9f))
    }

    @Test fun mergeKeepsOrder() {
        val out = file().also { PdfOps.merge(listOf(pdf(Color.RED), pdf(Color.BLUE, Color.GREEN)), it) }
        assertEquals(3, PdfOps.pageCountOrNull(out))
        near(Color.RED, out.page(0).at(.9f, .9f))
        near(Color.GREEN, out.page(2).at(.9f, .9f))
    }

    @Test fun arrangeReordersTurnsAndDrops() {
        val out = file().also { PdfOps.arrange(pdf(Color.RED, Color.BLUE, Color.GREEN), listOf(PageEdit(2), PageEdit(0, 90)), it) }
        assertEquals(2, PdfOps.pageCountOrNull(out))
        near(Color.GREEN, out.page(0).at(.9f, .9f))
        val turned = out.page(1)
        assertTrue(turned.width > turned.height)
        near(Color.WHITE, turned.at(.9f, .1f)) // Top left moves to top right when turned clockwise.
        near(Color.RED, turned.at(.1f, .1f))
    }

    @Test fun stampLandsWhereItWasPlacedOnEveryRotation() {
        val stamp = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        for (turn in listOf(0, 90, 180, 270)) {
            val turned = file().also { PdfOps.arrange(pdf(Color.YELLOW), listOf(PageEdit(0, turn)), it) }
            val out = file().also { PdfOps.stamp(turned, 0, stamp, .6f, .2f, .2f, .1f, it) }
            val page = out.page(0)
            near(Color.BLACK, page.at(.7f, .25f))
            assertTrue("turn $turn", page.at(.55f, .25f) != Color.BLACK && page.at(.7f, .35f) != Color.BLACK)
        }
    }

    @Test fun watermarkMarksThePageInAnyScript() {
        val source = file().also { PdfOps.fromImages(listOf(jpeg(Color.WHITE)), PageSize.A4, it) }
        for (tiled in listOf(true, false)) {
            val page = file().also { PdfOps.watermark(source, "سری 机密", .5f, Color.RED, tiled, it) }.page(0)
            val marked = (0 until page.width * page.height).count { i -> Color.blue(page.getPixel(i % page.width, i / page.width)) < 200 }
            assertTrue("marked $marked", marked > 200)
        }
    }

    @Test fun compressShrinksPictures() {
        val noise = Bitmap.createBitmap(2400, 3000, Bitmap.Config.ARGB_8888)
        val random = java.util.Random(1)
        noise.setPixels(IntArray(2400 * 3000) { Color.rgb(random.nextInt(256), 120, 90) }, 0, 2400, 0, 0, 2400, 3000)
        val source = file().also { out -> PdfOps.fromImages(listOf(file("jpg").also { ImageOps.saveJpeg(noise, it, 92) }), PageSize.A4, out) }
        val out = file()
        assertTrue(PdfOps.compress(source, 1100, 45, out))
        assertTrue("${out.length()} of ${source.length()}", out.length() < source.length() / 3)
        assertEquals(1, PdfOps.pageCountOrNull(out))
    }

    @Test fun cardAndPhotoSheets() {
        assertEquals(1, PdfOps.pageCountOrNull(file().also { PdfOps.cardSheet(listOf(jpeg(Color.RED, 856, 540), jpeg(Color.BLUE, 856, 540)), 85.6f, it) }))
        val sheet = file()
        assertEquals(8, PdfOps.photoSheet(jpeg(Color.RED, 700, 900), 35f, 45f, sheet))
        assertEquals(1, PdfOps.pageCountOrNull(sheet))
    }

    /** Black print, a blue pen stroke and a pale grey mark on unevenly lit paper. */
    private fun scan() = Bitmap.createBitmap(1000, 1300, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b)
        for (y in 0 until 1300) (245 - y / 20).let { v -> c.drawRect(0f, y.toFloat(), 1000f, y + 1f, Paint().apply { color = Color.rgb(v, v, v - 8) }) }
        c.drawText("DRAFT", 200f, 900f, Paint().apply { color = 0xFFCCCCCC.toInt(); textSize = 220f; isFakeBoldText = true })
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 20, 24); textSize = 54f }
        c.drawText("Invoice number 48213", 80f, 200f, ink)
        c.drawText("Total due 1250 dollars", 80f, 320f, ink)
        c.drawLine(100f, 1100f, 900f, 1150f, Paint().apply { color = Color.rgb(30, 60, 190); strokeWidth = 8f })
    }

    @Test fun cleanUpFilters() {
        val source = scan()
        val noInk = ImageOps.removeInk(source)
        near(Color.WHITE, noInk.getPixel(500, 1125))
        val noMark = ImageOps.removeFaintMarks(source)
        val left = (200 until 900).count { Color.red(noMark.getPixel(it, 820)) < 240 }
        assertEquals("grey pixels left", 0, left)
        assertTrue("text survived", (80 until 400).any { Color.red(noMark.getPixel(it, 185)) < 80 })
        val bw = ImageOps.filter(source, Filter.BW)
        assertEquals(Color.WHITE, bw.getPixel(950, 1290))
    }

    @Test fun textIsRead() {
        val text = Ocr.read(scan())
        assertTrue(text, "48213" in text && "Total due" in text)
        val docx = file("docx").also { Ocr.writeDocx(listOf(text, "a < b & c"), it) }
        java.util.zip.ZipFile(docx).use { z ->
            val xml = z.getInputStream(z.getEntry("word/document.xml"))
            val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml)
            assertTrue("a < b & c" in doc.documentElement.textContent)
        }
    }

    /** A PDF with selectable text and a bookmark that points at its page. */
    private fun textPdf(secret: String, rotation: Int = 0) = file().also { out ->
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            page.rotation = rotation
            doc.addPage(page)
            PDPageContentStream(doc, page).use {
                it.beginText(); it.setFont(PDType1Font.HELVETICA, 20f); it.newLineAtOffset(60f, 700f); it.showText(secret); it.endText()
            }
            val outline = PDDocumentOutline()
            outline.addLast(PDOutlineItem().apply { title = "Start"; setDestination(page) })
            doc.documentCatalog.documentOutline = outline
            doc.save(out)
        }
    }

    private fun everyStream(f: File) = PDDocument.load(f).use { doc ->
        doc.document.objects.mapNotNull { it.`object` as? COSStream }.joinToString("\n") { s -> s.createInputStream().use { String(it.readBytes(), Charsets.ISO_8859_1) } }
    }

    @Test fun hiddenTextIsGoneFromTheFile() {
        for (rotation in listOf(0, 90)) {
            val source = textPdf("SECRET4711", rotation)
            assertTrue("SECRET4711" in everyStream(source))
            val out = file().also { PdfOps.annotate(source, listOf(Mark.Hide(0, .5f, .5f, .1f, .4f)), it) }
            assertFalse("SECRET4711" in everyStream(out))
            assertFalse("SECRET" in PDDocument.load(out).use { PDFTextStripper().getText(it) })
            val (before, after) = source.page(0) to out.page(0)
            assertEquals(before.width > before.height, after.width > after.height)
            near(Color.BLACK, after.at(.3f, .45f))
            near(Color.WHITE, after.at(.7f, .45f))
        }
    }

    @Test fun marksLandWhereDrawnAndKeepText() {
        for (rotation in listOf(0, 90)) {
            val line = Mark.Stroke(0, listOf(PointF(.2f, .8f), PointF(.6f, .8f)), Color.RED, .02f, false)
            val source = textPdf("KEEPME", rotation)
            val out = file().also { PdfOps.annotate(source, listOf(line, Mark.Label(0, "سلام hi", .2f, .5f, .06f, Color.BLUE)), it) }
            // Sideways text comes out one letter per line, so compare it without white space.
            fun text(f: File) = PDDocument.load(f).use { PDFTextStripper().getText(it) }.filterNot(Char::isWhitespace)
            assertEquals("KEEPME", text(source))
            assertEquals("KEEPME", text(out))
            near(Color.RED, out.page(0).at(.4f, .8f))
            near(Color.WHITE, out.page(0).at(.8f, .8f))
        }
    }

    @Test fun pagesAreNumbered() {
        val source = file().also { PdfOps.fromImages(listOf(jpeg(Color.WHITE), jpeg(Color.WHITE)), PageSize.A4, it) }
        val page = file().also { PdfOps.numberPages(source, it) }.let { f -> PageRenderer(f).use { it.render(1, 800) } }
        assertTrue((300 until 500).any { x -> (page.height * 95 / 100 until page.height).any { y -> Color.red(page.getPixel(x, y)) < 120 } })
    }

    @Test fun pageRanges() {
        assertEquals(listOf(0, 1, 2, 4), parsePages("1-3, 5", 5))
        listOf("", "0", "6", "3-1", "a", "1-2-3", "1-").forEach { assertNull(it, parsePages(it, 5)) }
    }
}
