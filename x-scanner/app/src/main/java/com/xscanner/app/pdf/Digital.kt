package com.xscanner.app.pdf

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Rebuilds a scanned page: printed words become real text in a matching font, on white paper, and
 * everything else (photos, signatures, stamps, table lines) stays as a cleaned picture in its place.
 *
 * Text recognition makes mistakes, so each word is drawn in the chosen font and compared with the scan.
 * A word that doesn't look like its own picture is left as a picture.
 */
class Digital(private val assets: AssetManager) {
    private class Face(val file: String, val serif: Boolean, val bold: Boolean, val paint: Paint)

    /** A word as found on the page. [ink] is its tight outline, in pixels. */
    private class Word(val text: String, val ink: Rect, val color: Int, val paper: Int, val picture: FloatArray, val cols: Int)
    private class Line(val words: List<Word>, val face: Face, var size: Float)

    private val faces = listOf("Sans" to false, "Serif" to true).flatMap { (name, serif) ->
        listOf(false, true).map { bold ->
            val file = "fonts/Liberation$name-${if (bold) "Bold" else "Regular"}.ttf"
            Face(file, serif, bold, Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.createFromAsset(assets, file); textSize = EM })
        }
    }

    /** Returns how many words became text. */
    fun convert(file: File, out: File, onPage: (Int, Int) -> Unit): Int {
        var typed = 0
        PageRenderer(file).use { r ->
            PdfOps.newDocument().use { doc ->
                val fonts = HashMap<String, PDType0Font>()
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use { reader ->
                    fun read(b: Bitmap) = Tasks.await(reader.process(InputImage.fromBitmap(b, 0)))
                    for (i in 0 until r.pageCount) {
                        onPage(i, r.pageCount)
                        var scan = r.render(i, WIDTH)
                        var clean = ImageOps.filter(scan, Filter.MAGIC)
                        var text = read(clean)
                        val tilt = tilt(text)
                        if (abs(tilt) in 0.35f..10f) {
                            scan = turn(scan, -tilt)
                            clean = ImageOps.filter(scan, Filter.MAGIC)
                            text = read(clean)
                        }
                        typed += page(doc, scan, clean, text, r.ratios[i], fonts)
                        scan.recycle()
                        clean.recycle()
                    }
                }
                doc.save(out)
            }
        }
        return typed
    }

    private fun page(doc: PDDocument, scan: Bitmap, clean: Bitmap, text: Text, ratio: Float, fonts: HashMap<String, PDType0Font>): Int {
        val w = clean.width
        val h = clean.height
        val px = IntArray(w * h).also { clean.getPixels(it, 0, w, 0, 0, w, h) }
        val photos = photos(px, w, h)
        val lines = lines(text, px, w, h, photos)
        evenSizes(lines)

        // What is left once the typed words are taken off the page.
        for (word in lines.flatMap { it.words }) {
            val m = max(2, word.ink.height() / 10)
            for (y in max(0, word.ink.top - m) until min(h, word.ink.bottom + m)) for (x in max(0, word.ink.left - m) until min(w, word.ink.right + m)) px[y * w + x] = word.paper
        }
        for (i in px.indices) if (luma(px[i]) > 228 && spread(px[i]) < 24) px[i] = Color.WHITE
        clearEdges(px, w, h)
        for (p in photos) for (y in p.top until p.bottom) scan.getPixels(px, y * w + p.left, w, p.left, y, p.width(), 1)
        val rest = Rect(w, h, 0, 0)
        for (y in 0 until h) for (x in 0 until w) if (px[y * w + x] != Color.WHITE) {
            if (x < rest.left) rest.left = x
            if (x >= rest.right) rest.right = x + 1
            if (y < rest.top) rest.top = y
            if (y >= rest.bottom) rest.bottom = y + 1
        }

        val short = PDRectangle.A4.width
        val box = if (ratio <= 1) PDRectangle(short, short / ratio) else PDRectangle(short * ratio, short)
        val k = box.width / w
        val page = PDPage(box)
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
            if (rest.width() > 0 && rest.height() > 0) {
                val picture = Bitmap.createBitmap(px, rest.top * w + rest.left, w, rest.width(), rest.height(), Bitmap.Config.ARGB_8888)
                cs.drawImage(JPEGFactory.createFromImage(doc, picture, 0.88f), rest.left * k, box.height - rest.bottom * k, rest.width() * k, rest.height() * k)
                picture.recycle()
            }
            for (line in lines) {
                val font = fonts.getOrPut(line.face.file) { assets.open(line.face.file).use { PDType0Font.load(doc, it, true) } }
                // One baseline and one width for the whole line keep it looking typeset.
                val shapes = line.words.map { line.face.shape(it.text) }
                val base = median(line.words.indices.map { line.words[it].ink.bottom - shapes[it].bottom * line.size / EM })
                val stretch = (line.words.sumOf { it.ink.width() } / (shapes.sumOf { it.width() } * line.size / EM)).coerceIn(0.75f, 1.35f)
                val color = line.words.maxBy { it.ink.width() }.color
                cs.beginText()
                cs.setFont(font, line.size * k)
                cs.setNonStrokingColor(Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
                line.words.forEachIndexed { i, word ->
                    // Each word may differ a little from the line, so that the gaps between words stay right.
                    val own = (word.ink.width() / (shapes[i].width() * line.size / EM)).coerceIn(stretch * 0.9f, stretch * 1.08f)
                    val x = word.ink.left - shapes[i].left * line.size / EM * own
                    cs.setHorizontalScaling(own * 100)
                    cs.setTextMatrix(com.tom_roush.pdfbox.util.Matrix(1f, 0f, 0f, 1f, x * k, box.height - base * k))
                    cs.showText(word.text)
                }
                cs.endText()
            }
        }
        return lines.sumOf { it.words.size }
    }

    /**
     * The lines that can be typed. Letter style is decided for the whole page, and a block departs from it only
     * when it clearly looks different, so that one paragraph never mixes fonts.
     */
    private fun lines(text: Text, px: IntArray, w: Int, h: Int, photos: List<Rect>): List<Line> {
        class Found(val line: Text.Line, val words: List<Word>)
        val blocks = text.textBlocks.map { b ->
            b.lines.map { l -> Found(l, l.elements.mapNotNull { e -> e.boundingBox?.let { fitted(e.text, it, px, w, h, photos) } }) }.filter { it.words.isNotEmpty() }
        }.filter { it.isNotEmpty() }
        if (blocks.isEmpty()) return emptyList()

        // How much more the block looks like serif than sans, judged on its longest words.
        val lean = blocks.map { b ->
            val sample = b.flatMap { it.words }.sortedByDescending { it.text.length }.take(10)
            sample.map { word -> faces.filter { it.serif }.maxOf { likeness(word, it) } - faces.filter { !it.serif }.maxOf { likeness(word, it) } }
        }
        val pageSerif = lean.flatten().average() > 0
        // A word or two says little, so table cells and labels decide together.
        val smallSerif = lean.filter { it.size <= 3 }.flatten().let { if (it.isEmpty()) pageSerif else it.average() > 0 }
        // Ink compared with what the regular font would use. Bold print stands out from the rest of the page.
        val found = blocks.flatMapIndexed { i, b ->
            val average = lean[i].average()
            val serif = if (abs(average) * sqrt(lean[i].size.toDouble()) > 0.1) average > 0 else if (lean[i].size <= 3) smallSerif else pageSerif
            val regular = faces.first { it.serif == serif && !it.bold }
            b.map { f -> Triple(f, serif, f.words.sumOf { (weight(it, regular) * it.text.length).toDouble() }.toFloat() / f.words.sumOf { it.text.length }) }
        }
        val usual = median(found.flatMap { (f, _, weight) -> List(f.words.sumOf { it.text.length }) { weight } })
        return found.mapNotNull { (f, serif, weight) ->
            val face = faces.first { it.serif == serif && it.bold == (weight > min(usual, 1.35f) * 1.2f) }
            val scores = f.words.map { likeness(it, face) }
            val clear = f.words.indices.filter { scores[it] >= ALIKE }.sumOf { f.words[it].text.length }
            // A line that is mostly unclear is handwriting or decoration: leave all of it alone.
            if (clear * 2 < f.line.elements.sumOf { it.text.length }) return@mapNotNull null
            val good = f.words.filterIndexed { i, _ -> scores[i] >= ALIKE_NEAR }
            Line(good, face, median(good.map { it.ink.height() * EM / face.shape(it.text).height() }))
        }
    }

    private fun weight(word: Word, face: Face) = (word.picture.average() / draw(word, face).average()).toFloat()

    /**
     * The recogniser's boxes often cut a letter in half or catch the end of the next word. When a word doesn't look
     * right, the box is moved to the nearest gaps between letters and the version most like the font is kept.
     */
    private fun fitted(text: String, found: Rect, px: IntArray, w: Int, h: Int, photos: List<Rect>): Word? {
        val first = word(text, found, px, w, h, photos) ?: return null
        fun best(word: Word) = faces.maxOf { likeness(word, it) }
        var top = first to best(first)
        if (top.second > 0.8f) return first
        val dark = { x: Int -> x in 0 until w && (first.ink.top until first.ink.bottom).any { apart(px[it * w + x], first.paper) > 90 } }
        val reach = found.height()
        fun out(from: Int, step: Int): Int { var x = from; var n = 0; while (dark(x) && n++ < reach) x += step; return x }
        fun into(from: Int, step: Int): Int { var x = from; var n = 0; while (dark(x) && n++ < reach) x += step; while (!dark(x) && n++ < reach) x += step; return x }
        val lefts = listOf(first.ink.left, out(first.ink.left, -1) + 1, into(first.ink.left, 1)).distinct()
        val rights = listOf(first.ink.right, out(first.ink.right - 1, 1), into(first.ink.right - 1, -1) + 1).distinct()
        for (l in lefts) for (r in rights) {
            if (r - l < reach / 3 || (l == first.ink.left && r == first.ink.right)) continue
            val other = word(text, Rect(l, first.ink.top, r, first.ink.bottom), px, w, h, photos, side = 0) ?: continue
            val score = best(other)
            if (score > top.second + 0.05f) top = other to score
        }
        return top.first
    }

    /** Measures a word, or returns null when it can't be told apart cleanly from what is around it. */
    private fun word(text: String, found: Rect, px: IntArray, w: Int, h: Int, photos: List<Rect>, side: Int? = null): Word? {
        if (text.none { it.isLetterOrDigit() } || faces.any { !it.paint.hasAll(text) }) return null
        if (photos.any { it.contains(found.centerX(), found.centerY()) }) return null
        val m = max(2, found.height() / 14)
        val box = Rect(max(0, found.left - (side ?: m)), max(0, found.top - m), min(w, found.right + (side ?: m)), min(h, found.bottom + m))
        if (box.width() < 4 || box.height() < 8) return null

        val edge = ArrayList<Int>()
        for (x in box.left until box.right) { edge += px[box.top * w + x]; edge += px[(box.bottom - 1) * w + x] }
        for (y in box.top until box.bottom) { edge += px[y * w + box.left]; edge += px[y * w + box.right - 1] }
        fun mid(shift: Int) = edge.map { it shr shift and 255 }.sorted()[edge.size / 2]
        val paper = Color.rgb(mid(16), mid(8), mid(0))
        if (edge.count { apart(it, paper) < 45 } < edge.size * 0.6f) return null

        var most = 0
        for (y in box.top until box.bottom) for (x in box.left until box.right) most = max(most, apart(px[y * w + x], paper))
        if (most < 70) return null
        // Rows and columns with only a stray dark pixel don't count as part of the word.
        val rows = IntArray(box.height())
        val cols = IntArray(box.width())
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        for (y in box.top until box.bottom) for (x in box.left until box.right) {
            val p = px[y * w + x]
            val a = apart(p, paper)
            if (a > most * 0.45f) { rows[y - box.top]++; cols[x - box.left]++ }
            if (a > most * 0.75f) { r += Color.red(p); g += Color.green(p); b += Color.blue(p); n++ }
        }
        val ink = Rect(
            box.left + (cols.indexOfFirst { it > 0 }.takeIf { it >= 0 } ?: return null), box.top + (rows.indexOfFirst { it > 0 }.takeIf { it >= 0 } ?: return null),
            box.left + cols.indexOfLast { it > 0 } + 1, box.top + rows.indexOfLast { it > 0 } + 1,
        )
        if (ink.width() < 2 || ink.height() < 5) return null
        var color = Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        if (luma(color) < 110 && spread(color) < 40) color = Color.BLACK
        if (luma(color) > 215 && spread(color) < 40) color = Color.WHITE

        // A small copy of the word, for comparing with the font.
        val wide = (ROWS * ink.width() / ink.height()).coerceIn(4, 260)
        val picture = FloatArray(wide * ROWS)
        for (y in 0 until ROWS) for (x in 0 until wide) {
            val x0 = ink.left + x * ink.width() / wide; val x1 = max(x0 + 1, ink.left + (x + 1) * ink.width() / wide)
            val y0 = ink.top + y * ink.height() / ROWS; val y1 = max(y0 + 1, ink.top + (y + 1) * ink.height() / ROWS)
            var sum = 0
            for (yy in y0 until min(y1, h)) for (xx in x0 until min(x1, w)) sum += apart(px[yy * w + xx], paper)
            picture[y * wide + x] = sum.toFloat() / ((y1 - y0) * (x1 - x0)) / most
        }
        return Word(text, ink, color, if (luma(paper) > 228 && spread(paper) < 24) Color.WHITE else paper, picture, wide)
    }

    /** The word in [face], stretched to the shape it has on the page: 0 is paper and 1 is ink. */
    private fun draw(word: Word, face: Face): FloatArray {
        val shape = face.shape(word.text)
        val b = Bitmap.createBitmap(word.cols, ROWS, Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            scale(word.cols.toFloat() / shape.width(), ROWS.toFloat() / shape.height())
            translate(-shape.left.toFloat(), -shape.top.toFloat())
            drawText(word.text, 0f, 0f, face.paint)
        }
        val px = IntArray(word.cols * ROWS).also { b.getPixels(it, 0, word.cols, 0, 0, word.cols, ROWS) }
        b.recycle()
        return FloatArray(px.size) { (px[it] ushr 24) / 255f }
    }

    /** Correlation between the scanned word and the same word in [face]. 1 is identical. */
    private fun likeness(word: Word, face: Face): Float {
        val a = soften(word.picture, word.cols)
        val d = soften(draw(word, face), word.cols)
        val ma = a.average().toFloat()
        val md = d.average().toFloat()
        var ad = 0f; var aa = 0f; var dd = 0f
        for (i in a.indices) {
            val x = a[i] - ma; val y = d[i] - md
            ad += x * y; aa += x * x; dd += y * y
        }
        return if (aa == 0f || dd == 0f) 0f else ad / sqrt(aa * dd)
    }

    /** A small blur, so that letters a pixel out of place still count as the same. */
    private fun soften(a: FloatArray, w: Int) = FloatArray(a.size) { i ->
        var sum = 0f; var n = 0
        for (y in max(0, i / w - 1)..min(ROWS - 1, i / w + 1)) for (x in max(0, i % w - 2)..min(w - 1, i % w + 2)) { sum += a[y * w + x]; n++ }
        sum / n
    }

    /** Whitens shadows that reach in from the edge of the page. Stops at anything as dark or colourful as print. */
    private fun clearEdges(px: IntArray, w: Int, h: Int) {
        val queue = ArrayDeque<Int>()
        val seen = BooleanArray(px.size)
        fun visit(i: Int) { if (!seen[i] && luma(px[i]) > 110 && spread(px[i]) < 60) { seen[i] = true; queue += i } }
        for (x in 0 until w) { visit(x); visit((h - 1) * w + x) }
        for (y in 0 until h) { visit(y * w); visit(y * w + w - 1) }
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            // White paper is passed over only near the edge, where a shadow can be patchy.
            val x = i % w; val y = i / w
            if (px[i] == Color.WHITE && min(min(x, w - 1 - x), min(y, h - 1 - y)) > w / 60) continue
            px[i] = Color.WHITE
            if (x > 0) visit(i - 1)
            if (x < w - 1) visit(i + 1)
            if (y > 0) visit(i - w)
            if (y < h - 1) visit(i + w)
        }
        // Pale specks left where a shadow faded out, well away from anything printed.
        val margin = w / 10
        for (y in 0 until h) for (x in 0 until w) {
            if (x in margin until w - margin && y in margin until h - margin) continue
            val p = px[y * w + x]
            if (p == Color.WHITE || luma(p) < 180 || spread(p) > 50) continue
            val alone = (max(0, y - 4)..min(h - 1, y + 4)).none { yy -> (max(0, x - 4)..min(w - 1, x + 4)).any { xx -> px[yy * w + xx].let { luma(it) < 140 || spread(it) > 60 } } }
            if (alone) px[y * w + x] = Color.WHITE
        }
    }

    /** Areas filled with many colours. Flat areas, such as a coloured table heading, are not photos. */
    private fun photos(px: IntArray, w: Int, h: Int): List<Rect> {
        val t = max(8, w / 80)
        val tw = w / t
        val th = h / t
        val full = BooleanArray(tw * th) { i ->
            var n = 0
            for (y in i / tw * t until (i / tw + 1) * t step 2) for (x in i % tw * t until (i % tw + 1) * t step 2) px[y * w + x].let { if (luma(it) < 215 || spread(it) > 45) n++ }
            n * 4 > t * t * 0.6f
        }
        val found = ArrayList<Rect>()
        val seen = BooleanArray(full.size)
        for (start in full.indices) {
            if (!full[start] || seen[start]) continue
            val queue = ArrayDeque(listOf(start))
            seen[start] = true
            val r = Rect(tw, th, 0, 0)
            var count = 0
            while (queue.isNotEmpty()) {
                val i = queue.removeFirst()
                val x = i % tw; val y = i / tw
                count++
                r.set(min(r.left, x), min(r.top, y), max(r.right, x + 1), max(r.bottom, y + 1))
                for ((nx, ny) in listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) if (nx in 0 until tw && ny in 0 until th) {
                    val j = ny * tw + nx
                    if (full[j] && !seen[j]) { seen[j] = true; queue += j }
                }
            }
            if (min(r.width(), r.height()) < 4 || count * 80 < tw * th || count * 2 < r.width() * r.height()) continue
            val area = Rect(max(0, r.left * t - t / 2), max(0, r.top * t - t / 2), min(w, r.right * t + t / 2), min(h, r.bottom * t + t / 2))
            val colors = HashMap<Int, Int>()
            var total = 0
            for (y in area.top until area.bottom step 3) for (x in area.left until area.right step 3) { colors.merge(px[y * w + x] shr 4 and 0x0F0F0F, 1, Int::plus); total++ }
            if (colors.values.max() * 5 < total * 2) found += tighten(area, px, w)
        }
        return found
    }

    /** Moves each side of [r] inwards to where the photo starts. */
    private fun tighten(r: Rect, px: IntArray, w: Int): Rect {
        fun ink(p: Int) = luma(p) < 215 || spread(p) > 45
        fun row(y: Int) = (r.left until r.right).count { ink(px[y * w + it]) } * 2 > r.width()
        fun col(x: Int) = (r.top until r.bottom).count { ink(px[it * w + x]) } * 2 > r.height()
        val limit = w / 40
        val top = (r.top..r.top + limit).firstOrNull(::row) ?: r.top
        val bottom = (r.bottom - 1 downTo r.bottom - limit).firstOrNull(::row) ?: (r.bottom - 1)
        val left = (r.left..r.left + limit).firstOrNull(::col) ?: r.left
        val right = (r.right - 1 downTo r.right - limit).firstOrNull(::col) ?: (r.right - 1)
        return Rect(left + 1, top + 1, right, bottom)
    }

    /** Lines of nearly the same size are given exactly the same size. */
    private fun evenSizes(lines: List<Line>) {
        val sorted = lines.sortedBy { it.size }
        var from = 0
        while (from < sorted.size) {
            var to = from
            while (to < sorted.size && sorted[to].size <= sorted[from].size * 1.12f) to++
            val size = median(sorted.subList(from, to).flatMap { l -> List(l.words.size) { l.size } })
            for (i in from until to) sorted[i].size = size
            from = to
        }
    }

    /** Degrees by which the lines of text slope down to the right. */
    private fun tilt(text: Text): Float {
        val slopes = text.textBlocks.flatMap { it.lines }.filter { it.text.length > 8 }.mapNotNull { line ->
            line.cornerPoints?.let { Math.toDegrees(atan2((it[1].y - it[0].y).toDouble(), (it[1].x - it[0].x).toDouble())).toFloat() }
        }
        return if (slopes.size < 3) 0f else median(slopes)
    }

    private fun turn(b: Bitmap, degrees: Float): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        // The corners uncovered by turning get the paper's own colour at the page edge.
        out.eraseColor(b.getPixel(b.width / 2, min(b.height - 1, b.height / 100)))
        Canvas(out).drawBitmap(b, Matrix().apply { setRotate(degrees, b.width / 2f, b.height / 2f) }, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        b.recycle()
        return out
    }

    private fun Face.shape(text: String) = Rect().also { paint.getTextBounds(text, 0, text.length, it) }
    private fun Paint.hasAll(text: String) = text.all { !it.isSurrogate() && hasGlyph(it.toString()) }
    private fun median(values: List<Float>) = values.sorted()[values.size / 2]
    private fun luma(p: Int) = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
    private fun spread(p: Int) = max(Color.red(p), max(Color.green(p), Color.blue(p))) - min(Color.red(p), min(Color.green(p), Color.blue(p)))
    private fun apart(a: Int, b: Int) = max(abs(Color.red(a) - Color.red(b)), max(abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b))))

    private companion object {
        const val WIDTH = 2000 // about 240 dots per inch on A4
        const val EM = 1000f
        const val ROWS = 28
        /** How alike a word and its font must be, and the lower bar for a word in a line that is otherwise clear. */
        const val ALIKE = 0.6f
        const val ALIKE_NEAR = 0.4f
    }
}
