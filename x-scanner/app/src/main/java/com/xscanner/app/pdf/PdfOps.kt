package com.xscanner.app.pdf

import com.xscanner.app.Option
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.security.SecureRandom
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A message that is safe to show to the user as is. */
class UserError(message: String) : Exception(message)

enum class PageSize(override val label: String, override val detail: String, val rect: PDRectangle?) : Option {
    AUTO("Fit to scan", "Pages take the shape of the scan", null),
    A4("A4", "210 × 297 mm", PDRectangle.A4),
    LETTER("Letter", "8.5 × 11 in", PDRectangle.LETTER),
}

/** One page of an edited document: which source page it is and how far it was turned. */
data class PageEdit(val source: Int, val rotation: Int = 0)

/** File-in, file-out PDF operations. None of them modify their input. */
object PdfOps {
    /** Set at startup. Holds scratch files, so large PDFs do not have to fit in memory. */
    lateinit var tempDir: File

    private val memory get() = MemoryUsageSetting.setupMixed(16L * 1024 * 1024).setTempDir(tempDir)
    internal fun newDocument() = PDDocument(memory)
    private const val MM = 72f / 25.4f

    private fun load(file: File, password: String = "", editing: Boolean = true): PDDocument {
        val doc = PDDocument.load(file, password, memory)
        if (doc.isEncrypted) {
            if (editing && !doc.currentAccessPermission.canModify()) {
                doc.close()
                throw UserError("The owner of this PDF doesn't allow changes to it.")
            }
            doc.isAllSecurityToBeRemoved = true
        }
        return doc
    }

    /** Page count, or null when a password is needed. Throws if the file is not a readable PDF. */
    fun pageCountOrNull(file: File): Int? = try {
        PDDocument.load(file, memory).use { it.numberOfPages }
    } catch (e: InvalidPasswordException) {
        null
    }

    /** Writes a decrypted copy to [out]. Returns false if the password is wrong. */
    fun unlock(file: File, password: String, out: File): Boolean = try {
        load(file, password, editing = false).use { it.save(out) }
        true
    } catch (e: InvalidPasswordException) {
        false
    }

    fun lock(file: File, password: String, out: File) = load(file).use { doc ->
        // The owner password is random so that the one the user typed is the only key they need.
        val owner = ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val policy = StandardProtectionPolicy(owner, password, AccessPermission())
        policy.encryptionKeyLength = 256
        policy.isPreferAES = true
        doc.protect(policy)
        doc.save(out)
    }

    // ---- creating -------------------------------------------------------------------------

    fun fromImages(jpegs: List<File>, size: PageSize, out: File) = PDDocument(memory).use { doc ->
        jpegs.forEach { file ->
            val image = file.inputStream().use { JPEGFactory.createFromStream(doc, it) }
            val landscape = image.width > image.height
            val base = size.rect
            val box = when {
                base == null -> {
                    // Keep the picture's shape, with its short side as wide as an A4 page.
                    val k = PDRectangle.A4.width / min(image.width, image.height)
                    PDRectangle(image.width * k, image.height * k)
                }
                landscape -> PDRectangle(base.height, base.width)
                else -> base
            }
            val page = PDPage(box)
            doc.addPage(page)
            val k = min(box.width / image.width, box.height / image.height)
            val w = image.width * k
            val h = image.height * k
            PDPageContentStream(doc, page).use { it.drawImage(image, (box.width - w) / 2, (box.height - h) / 2, w, h) }
        }
        doc.save(out)
    }

    /** Both sides of a card on one A4 page, at the card's real size so a print matches the original. */
    fun cardSheet(jpegs: List<File>, widthMm: Float, out: File) = PDDocument(memory).use { doc ->
        val box = PDRectangle.A4
        val page = PDPage(box)
        doc.addPage(page)
        val images = jpegs.map { f -> f.inputStream().use { JPEGFactory.createFromStream(doc, it) } }
        PDPageContentStream(doc, page).use { cs ->
            val slot = box.height / (images.size + 1)
            images.forEachIndexed { i, image ->
                val long = widthMm * MM
                val k = long / max(image.width, image.height)
                val w = image.width * k
                val h = image.height * k
                cs.drawImage(image, (box.width - w) / 2, box.height - slot * (i + 1) - h / 2, w, h)
            }
        }
        doc.save(out)
    }

    /** As many copies of a portrait as fit on a 4 x 6 inch photo print. Returns the number of copies. */
    fun photoSheet(jpeg: File, widthMm: Float, heightMm: Float, out: File): Int = PDDocument(memory).use { doc ->
        val w = widthMm * MM
        val h = heightMm * MM
        val gap = 2 * MM
        fun fit(total: Float, item: Float) = ((total - gap) / (item + gap)).toInt()
        val portrait = PDRectangle(4 * 72f, 6 * 72f)
        val wide = PDRectangle(6 * 72f, 4 * 72f)
        val box = listOf(portrait, wide).maxBy { fit(it.width, w) * fit(it.height, h) }
        val cols = fit(box.width, w)
        val rows = fit(box.height, h)
        val page = PDPage(box)
        doc.addPage(page)
        val image = jpeg.inputStream().use { JPEGFactory.createFromStream(doc, it) }
        val left = (box.width - cols * w - (cols - 1) * gap) / 2
        val bottom = (box.height - rows * h - (rows - 1) * gap) / 2
        PDPageContentStream(doc, page).use { cs ->
            for (r in 0 until rows) for (c in 0 until cols) cs.drawImage(image, left + c * (w + gap), bottom + r * (h + gap), w, h)
        }
        doc.save(out)
        cols * rows
    }

    // ---- pages ----------------------------------------------------------------------------

    fun merge(files: List<File>, out: File) = PDDocument(memory).use { target ->
        val merger = PDFMergerUtility()
        val open = mutableListOf<PDDocument>()
        try {
            files.forEach { f -> load(f).also { open += it; merger.appendDocument(target, it) } }
            target.save(out)
        } finally {
            open.forEach { it.close() }
        }
    }

    /** Rebuilds the document from [pages]: this is how pages are reordered, turned, deleted and extracted. */
    fun arrange(file: File, pages: List<PageEdit>, out: File) {
        if (pages.isEmpty()) throw UserError("A PDF needs at least one page.")
        load(file).use { doc ->
            val source = doc.pages.toList()
            PDDocument(memory).use { target ->
                pages.forEach { edit ->
                    val from = source[edit.source]
                    val page = target.importPage(from)
                    // Resources and boxes can be inherited from the page tree, which importPage doesn't follow.
                    page.resources = from.resources
                    page.mediaBox = from.mediaBox
                    page.cropBox = from.cropBox
                    page.rotation = (from.rotation + edit.rotation).mod(360)
                }
                target.save(out)
            }
        }
    }

    // ---- content --------------------------------------------------------------------------

    /**
     * Draws [stamp] on a page. The box is in fractions of the page as it is seen on screen, with the
     * origin at the top left, so it stays right for pages that carry a rotation flag.
     */
    fun stamp(file: File, pageIndex: Int, stamp: Bitmap, left: Float, top: Float, width: Float, height: Float, out: File) =
        load(file).use { doc ->
            val page = doc.getPage(pageIndex)
            val image = LosslessFactory.createFromImage(doc, stamp)
            PDPageContentStream(doc, page, AppendMode.APPEND, true, true).use { cs ->
                val (w, h) = cs.toVisualSpace(page)
                cs.drawImage(image, left * w, h - (top + height) * h, width * w, height * h)
            }
            doc.save(out)
        }

    /**
     * Adds [marks] to the pages. A page with hidden areas is rebuilt as a picture and its old content is
     * dropped, because a box drawn over text would leave the text in the file for anyone to copy.
     */
    fun annotate(file: File, marks: List<Mark>, out: File) = PageRenderer(file).use { renderer ->
        load(file).use { doc ->
            marks.groupBy { it.page }.forEach { (index, onPage) ->
                val page = doc.getPage(index)
                val ratio = renderer.ratios[index]
                val hidden = onPage.filterIsInstance<Mark.Hide>()
                if (hidden.isNotEmpty()) {
                    val picture = renderer.render(index, 2000)
                    val canvas = Canvas(picture)
                    hidden.forEach { MarkPainter.draw(canvas, it, picture.width.toFloat(), picture.height.toFloat()) }
                    val turned = page.rotation.mod(180) != 0
                    val box = page.cropBox.let { if (turned) PDRectangle(it.height, it.width) else PDRectangle(it.width, it.height) }
                    // Emptied in place: bookmarks can point at the page object and would keep a replaced one alive.
                    val dict = page.cosObject
                    val parent = dict.getItem(COSName.PARENT)
                    dict.clear()
                    dict.setItem(COSName.TYPE, COSName.PAGE)
                    dict.setItem(COSName.PARENT, parent)
                    val clean = PDPage(dict)
                    clean.resources = PDResources()
                    clean.mediaBox = box
                    clean.cropBox = box
                    clean.rotation = 0
                    val image = JPEGFactory.createFromImage(doc, picture, 0.88f)
                    PDPageContentStream(doc, clean).use { it.drawImage(image, 0f, 0f, box.width, box.height) }
                    // Form values and accessibility text can repeat what was on the page.
                    doc.documentCatalog.acroForm = null
                    doc.documentCatalog.structureTreeRoot = null
                }
                val visible = onPage - hidden.toSet()
                if (visible.isNotEmpty()) {
                    val target = doc.getPage(index)
                    val image = LosslessFactory.createFromImage(doc, MarkPainter.overlay(visible, ratio))
                    PDPageContentStream(doc, target, AppendMode.APPEND, true, true).use { cs ->
                        val (w, h) = cs.toVisualSpace(target)
                        cs.drawImage(image, 0f, 0f, w, h)
                    }
                }
            }
            doc.save(out)
        }
    }

    /** Prints "1 / 12" at the bottom of every page. */
    fun numberPages(file: File, out: File) = load(file).use { doc ->
        val total = doc.numberOfPages
        doc.pages.forEachIndexed { i, page ->
            val image = LosslessFactory.createFromImage(doc, textBitmap("${i + 1} / $total", 0xFF374151.toInt()))
            PDPageContentStream(doc, page, AppendMode.APPEND, true, true).use { cs ->
                val (w, h) = cs.toVisualSpace(page)
                val ih = min(w, h) * 0.026f
                val iw = ih * image.width / image.height
                cs.drawImage(image, (w - iw) / 2, h * 0.02f, iw, ih)
            }
        }
        doc.save(out)
    }

    fun watermark(file: File, text: String, opacity: Float, color: Int, tiled: Boolean, out: File) = load(file).use { doc ->
        // Drawn as a picture so that any language works without embedding fonts.
        val mark = LosslessFactory.createFromImage(doc, textBitmap(text, color))
        val aspect = mark.width.toFloat() / mark.height
        doc.pages.forEach { page ->
            PDPageContentStream(doc, page, AppendMode.APPEND, true, true).use { cs ->
                val (w, h) = cs.toVisualSpace(page)
                cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = opacity })
                val diagonal = sqrt(w * w + h * h)
                fun draw(cx: Float, cy: Float, maxWidth: Float) {
                    val mw = min(maxWidth, diagonal * 0.14f * aspect)
                    val mh = mw / aspect
                    cs.saveGraphicsState()
                    cs.transform(Matrix.getRotateInstance(Math.toRadians(38.0), cx, cy))
                    cs.drawImage(mark, -mw / 2, -mh / 2, mw, mh)
                    cs.restoreGraphicsState()
                }
                if (tiled) {
                    for (r in 0..3) for (c in 0..1) draw(w * (0.27f + 0.46f * c), h * (0.14f + 0.24f * r), w * 0.36f)
                } else {
                    draw(w / 2, h / 2, diagonal * 0.62f)
                }
            }
        }
        doc.save(out)
    }

    /**
     * Shrinks embedded pictures and leaves text and vector content untouched.
     * Returns false when no smaller file could be made.
     */
    fun compress(file: File, maxSide: Int, quality: Int, out: File): Boolean {
        load(file).use { doc ->
            val done = HashMap<Any, PDImageXObject?>()
            doc.pages.forEach { page -> page.resources?.let { shrink(doc, it, maxSide, quality, done, 0) } }
            doc.save(out)
        }
        return out.length() < file.length() * 0.97
    }

    private fun shrink(doc: PDDocument, res: PDResources, maxSide: Int, quality: Int, done: HashMap<Any, PDImageXObject?>, depth: Int) {
        if (depth > 4) return
        val names: List<COSName> = res.xObjectNames.toList()
        for (name in names) {
            val x = runCatching { res.getXObject(name) }.getOrNull()
            if (x is PDFormXObject) x.resources?.let { shrink(doc, it, maxSide, quality, done, depth + 1) }
            if (x !is PDImageXObject) continue
            val smaller = done.getOrPut(x.cosObject) { runCatching { recode(doc, x, maxSide, quality) }.getOrNull() }
            if (smaller != null) res.put(name, smaller)
        }
    }

    private fun recode(doc: PDDocument, x: PDImageXObject, maxSide: Int, quality: Int): PDImageXObject? {
        // Masks carry transparency, which JPEG cannot hold; tiny images are not worth it.
        if (x.isStencil || x.softMask != null || x.mask != null || max(x.width, x.height) < 200) return null
        if (x.width.toLong() * x.height > 40_000_000L) return null
        val full = x.image ?: return null
        val k = min(1f, maxSide.toFloat() / max(full.width, full.height))
        val scaled = if (k < 1f) Bitmap.createScaledBitmap(full, (full.width * k).roundToInt().coerceAtLeast(1), (full.height * k).roundToInt().coerceAtLeast(1), true) else full
        val result = JPEGFactory.createFromImage(doc, scaled, quality / 100f)
        if (scaled !== full) scaled.recycle()
        full.recycle()
        return result.takeIf { it.cosObject.length < x.cosObject.length }
    }

    /** Redraws every page as a picture after [filter]. Selectable text is lost, so only clean-up tools use this. */
    fun repaint(file: File, out: File, onPage: (Int, Int) -> Unit, filter: (Bitmap) -> Bitmap) {
        PageRenderer(file).use { r ->
            PDDocument(memory).use { doc ->
                for (i in 0 until r.pageCount) {
                    onPage(i, r.pageCount)
                    val result = filter(r.render(i, 1654)) // 200 dpi on A4
                    val ratio = r.ratios[i]
                    val short = PDRectangle.A4.width
                    val box = if (ratio <= 1) PDRectangle(short, short / ratio) else PDRectangle(short * ratio, short)
                    val page = PDPage(box)
                    doc.addPage(page)
                    val image = JPEGFactory.createFromImage(doc, result, 0.85f)
                    PDPageContentStream(doc, page).use { it.drawImage(image, 0f, 0f, box.width, box.height) }
                    result.recycle()
                }
                doc.save(out)
            }
        }
    }

    /**
     * Changes coordinates so that (0,0) is the bottom left of the page as displayed, and returns the displayed size.
     */
    private fun PDPageContentStream.toVisualSpace(page: PDPage): Pair<Float, Float> {
        val b = page.cropBox
        val (x, y) = b.lowerLeftX to b.lowerLeftY
        return when (page.rotation.mod(360)) {
            90 -> { transform(Matrix(0f, 1f, -1f, 0f, x + b.width, y)); b.height to b.width }
            180 -> { transform(Matrix(-1f, 0f, 0f, -1f, x + b.width, y + b.height)); b.width to b.height }
            270 -> { transform(Matrix(0f, -1f, 1f, 0f, x, y + b.height)); b.height to b.width }
            else -> { transform(Matrix(1f, 0f, 0f, 1f, x, y)); b.width to b.height }
        }
    }

    private fun textBitmap(text: String, color: Int): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 160f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val width = paint.measureText(text).coerceAtLeast(1f)
        if (width > 2400f) paint.textSize *= 2400f / width
        val fm = paint.fontMetrics
        val bitmap = Bitmap.createBitmap(paint.measureText(text).roundToInt().coerceAtLeast(1) + 8, (fm.descent - fm.ascent).roundToInt() + 8, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.TRANSPARENT)
        Canvas(bitmap).drawText(text, 4f, 4f - fm.ascent, paint)
        return bitmap
    }
}
