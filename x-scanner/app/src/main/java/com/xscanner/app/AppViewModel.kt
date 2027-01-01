package com.xscanner.app

import android.app.Activity
import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.xscanner.app.ads.Rewards
import com.xscanner.app.data.BookOptions
import com.xscanner.app.data.BookScan
import com.xscanner.app.data.Doc
import com.xscanner.app.data.Folder
import com.xscanner.app.pdf.Digital
import com.xscanner.app.pdf.Filter
import com.xscanner.app.pdf.ImageOps
import com.xscanner.app.pdf.Mark
import com.xscanner.app.pdf.Ocr
import com.xscanner.app.pdf.PageEdit
import com.xscanner.app.pdf.PageRenderer
import com.xscanner.app.pdf.PageSize
import com.xscanner.app.pdf.PdfOps
import com.xscanner.app.pdf.UserError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

sealed interface Screen {
    data class Viewer(val docId: String) : Screen
    data class Arrange(val docId: String) : Screen
    data class Sign(val docId: String) : Screen
    /** [start] is the drawing tool selected first. */
    data class Markup(val docId: String, val start: Tool) : Screen
    data class PlaceImage(val docId: String, val image: File) : Screen
    data class FolderView(val folderId: String) : Screen
    data class Pick(val tool: Tool) : Screen
    data class Crop(val photo: File) : Screen
    /** The camera for scanning many pages in one go. */
    data class Book(val spread: Boolean) : Screen
    data class IdPhoto(val photo: File) : Screen
    data class TextResult(val name: String, val pages: List<String>) : Screen
    data object Settings : Screen
    data object Premium : Screen
}

sealed interface Sheet {
    /** [tool] is null when the user asked for an ad without choosing a tool. */
    data class Pro(val tool: Tool?) : Sheet
    data class Password(val doc: Doc, val wrong: Boolean = false, val then: () -> Unit) : Sheet
    data class Options(val tool: Tool, val doc: Doc, val offered: Boolean = false) : Sheet
    /** What to scan, from the camera button. */
    data object Scan : Sheet
    /** What to do with a long scan that isn't finished. */
    data object UnfinishedBook : Sheet
    data class Done(val title: String, val detail: String, val docs: List<Doc>) : Sheet
}

/** Things only the activity can do. */
sealed interface Request {
    data class Scan(val pageLimit: Int) : Request
    /** One photo with the phone's own camera app, for phones without Google's scanner. */
    data object Camera : Request
    data object PickImages : Request
    data object PickPdfs : Request
    data object PickPhoto : Request
    data class SaveCopy(val name: String) : Request
    data class SaveBackup(val name: String) : Request
    data class Start(val intent: Intent) : Request
}

class AppViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val library = (app as XApp).library
    val rewards = (app as XApp).rewards
    val state = library.state

    val settings = Settings(app)
    private val cache = app.cacheDir
    private val openDir = File(cache, "open")
    private val passwords = HashMap<String, String>()

    val stack = mutableStateListOf<Screen>()
    var sheet by mutableStateOf<Sheet?>(null)
    var busy by mutableStateOf<String?>(null)
        private set
    /** True while the app lock hides everything. */
    var hidden by mutableStateOf(settings.appLock)
        private set
    private var leftAt = 0L

    private val requestQueue = Channel<Request>(Channel.UNLIMITED)
    val requests = requestQueue.receiveAsFlow()
    private val messageQueue = Channel<String>(Channel.UNLIMITED)
    val messages = messageQueue.receiveAsFlow()
    val premium = (app as XApp).premium.also { it.tell = ::say }

    // These outlive the process: Android may kill the app while the camera is in front.
    private var scanTool: Tool
        get() = Tool.valueOf(saved["scanTool"] ?: Tool.SCAN_DOC.name)
        set(v) { saved["scanTool"] = v.name }
    private var appendTo: String?
        get() = saved["appendTo"]
        set(v) { saved["appendTo"] = v }
    private var folderFor: String?
        get() = saved["folderFor"]
        set(v) { saved["folderFor"] = v }
    /** Where the next single photo goes: a document id, "text", or null for an ID photo. */
    private var photoFor: String?
        get() = saved["photoFor"]
        set(v) { saved["photoFor"] = v }
    private var savingDoc: String?
        get() = saved["savingDoc"]
        set(v) { saved["savingDoc"] = v }

    /** Pages photographed so far, when pages are taken one at a time with the camera app. */
    private var batch: List<String>
        get() = saved.get<ArrayList<String>>("batch").orEmpty()
        set(v) { saved["batch"] = ArrayList(v) }
    private val batchDir = File(cache, "batch")

    init {
        settings.starts++
        if (batch.isEmpty()) clear(batchDir)
        // Decrypted copies and shared files never survive a restart.
        listOf("share", "work", "open").forEach { clear(File(cache, it)) }
        // Photos from scans that were given up. A recent one may still be on its way back from the camera app.
        File(cache, "camera").listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
    }

    // ---- scanning a book ------------------------------------------------------------------

    val book = BookScan(app)
    private val bookWork = Dispatchers.IO.limitedParallelism(1)

    init { if (book.pages.value > 0) sheet = Sheet.UnfinishedBook }

    /** Files the photo and starts turning it into pages while the next one is being taken. */
    fun pageTaken(photo: File, options: BookOptions) {
        try { book.add(photo, options) } catch (e: IOException) { return say("That photo couldn't be saved. Is storage full?") }
        viewModelScope.launch(bookWork) {
            // A failure here isn't final: the photo is kept and tried again when the book is saved.
            try { book.processNext() } catch (e: Exception) { Log.w(TAG, "Page not processed yet", e) } catch (e: OutOfMemoryError) { Log.w(TAG, "Page not processed yet", e) }
        }
    }

    fun resumeBook() { sheet = null; if (stack.lastOrNull() !is Screen.Book) open(Screen.Book(scanTool != Tool.MANY)) }

    fun discardBook() { sheet = null; stack.removeAll { it is Screen.Book }; book.discard() }

    fun finishBook() {
        sheet = null
        work("Saving pages") {
            var skipped = 0
            withContext(bookWork) {
                val total = book.waiting()
                var i = 0
                while (book.waiting() > 0) {
                    progress("Preparing photo", i.coerceAtMost(total - 1), total)
                    try { book.processNext() } catch (e: UserError) { book.skipUnreadable(); skipped++ }
                    i++
                }
            }
            busy = "Making the PDF"
            val pages = book.finished()
            if (pages.isEmpty()) throw UserError("Those photos were damaged. Please take them again.")
            val out = temp()
            PdfOps.fromImages(pages, settings.pageSize, out)
            val doc = library.add(out, settings.nameStyle.name(if (scanTool == Tool.MANY) "Scan" else "Book"), folderFor)
            folderFor = null
            book.discard()
            withContext(Dispatchers.Main) { stack.removeAll { it is Screen.Book }; open(Screen.Viewer(doc.id)) }
            if (skipped > 0) say(if (skipped == 1) "One photo was damaged and left out. Check your pages." else "$skipped photos were damaged and left out. Check your pages.")
        }
    }

    // ---- navigation -----------------------------------------------------------------------

    fun open(screen: Screen) { if (stack.lastOrNull() != screen) stack.add(screen) }

    fun back() {
        if (stack.lastOrNull() is Screen.Book && book.pages.value > 0) { sheet = Sheet.UnfinishedBook; return }
        // Leaving the camera part-way keeps the pages already taken.
        if (stack.lastOrNull() is Screen.Crop && batch.isNotEmpty()) return finishBatch()
        stack.removeLastOrNull()
        if (stack.isEmpty() && busy == null) closeUnlocked()
    }

    private fun closeUnlocked() {
        passwords.clear()
        clear(openDir)
    }

    fun openDoc(doc: Doc) = withOpen(listOf(doc)) { open(Screen.Viewer(doc.id)) }

    fun say(message: String) { messageQueue.trySend(message) }

    // ---- app lock -------------------------------------------------------------------------

    fun appLeft() { leftAt = SystemClock.elapsedRealtime() }

    /** A short trip, such as to the camera or a file picker, doesn't lock the app. */
    fun appEntered() { if (settings.appLock && leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > LOCK_AFTER_MS) hidden = true }

    fun unlockApp() { hidden = false }

    /** Shows the free trial once, from the second start on, if nothing else is going on. */
    fun suggestTrial() {
        if (settings.starts < 2 || settings.trialShown || premium.active.value || hidden || sheet != null || busy != null || stack.isNotEmpty()) return
        settings.trialShown = true
        open(Screen.Premium)
    }

    // ---- tools ----------------------------------------------------------------------------

    /** The camera button. */
    fun startScan() { if (settings.scanMenu) sheet = Sheet.Scan else use(Tool.SCAN_DOC) }

    /** Entry point for every tool. [doc] skips the picker when a document is already open. */
    fun use(tool: Tool, doc: Doc? = null) = gate(tool) {
        when (tool.input) {
            Input.SCANNER -> scan(tool)
            Input.PHOTO -> { photoFor = null; requestQueue.trySend(Request.PickPhoto) }
            Input.IMAGES -> { appendTo = null; folderFor = null; requestQueue.trySend(Request.PickImages) }
            Input.PDF -> if (doc != null) choose(tool, listOf(doc)) else open(Screen.Pick(tool))
            Input.PDFS -> open(Screen.Pick(tool))
        }
    }

    private var afterAd: (() -> Unit)? = null

    private fun gate(tool: Tool, action: () -> Unit) {
        if (!tool.pro || premium.active.value || rewards.isPro) return action()
        afterAd = action
        sheet = Sheet.Pro(tool)
    }

    fun watchAd(activity: Activity) {
        val hasTool = (sheet as? Sheet.Pro)?.tool != null
        val action = afterAd.takeIf { hasTool }
        afterAd = null
        sheet = null
        viewModelScope.launch {
            busy = "Loading ad"
            val outcome = try { rewards.watch(activity) } finally { busy = null }
            when (outcome) {
                Rewards.Outcome.EARNED -> { say("Pro tools are open for ${com.xscanner.app.ads.REWARD_MINUTES} minutes"); action?.invoke() }
                Rewards.Outcome.CLOSED_EARLY -> say("Watch the ad to the end to open Pro tools")
                Rewards.Outcome.UNAVAILABLE ->
                    if (action != null) { say("No ad available, so this one's on us"); action() }
                    else say("No ad available right now. Try again in a moment.")
            }
        }
    }

    /** The user closed what they were working on. Now and then that is a moment for an ad. */
    fun breather(activity: Activity) {
        if (premium.active.value || hidden || busy != null || sheet != null || stack.isNotEmpty()) return
        rewards.breather(activity)
    }

    /** The user picked the input for [tool]. */
    fun choose(tool: Tool, docs: List<Doc>) {
        val doc = docs.firstOrNull() ?: return
        if (tool == Tool.UNLOCK) {
            if (!doc.locked) return say("${doc.name} isn't locked")
            return withOpen(docs) {
                leavePicker()
                work("Removing password") {
                    library.replace(doc.id, plain(doc).copyTo(temp(), overwrite = true))
                    passwords.remove(doc.id)
                    done("Password removed", "Anyone with the file can open it now.", listOf(library.doc(doc.id)!!))
                }
            }
        }
        if (tool == Tool.LOCK && doc.locked) return say("${doc.name} is already locked")
        withOpen(docs) {
            leavePicker()
            when (tool) {
                Tool.MERGE -> merge(docs)
                Tool.ARRANGE -> open(Screen.Arrange(doc.id))
                Tool.SIGN -> open(Screen.Sign(doc.id))
                Tool.ADD_TEXT, Tool.MARKUP, Tool.HIDE -> open(Screen.Markup(doc.id, tool))
                Tool.ADD_IMAGE -> { photoFor = doc.id; requestQueue.trySend(Request.PickPhoto) }
                Tool.PAGE_NUMBERS -> numberPages(doc)
                Tool.OCR -> readText(doc)
                Tool.PDF_TO_WORD -> toWord(doc)
                Tool.PDF_TO_IMAGE -> toImages(doc)
                else -> sheet = Sheet.Options(tool, doc)
            }
        }
    }

    private fun leavePicker() { if (stack.lastOrNull() is Screen.Pick) stack.removeAt(stack.lastIndex) }

    private fun numberPages(doc: Doc) = work("Adding page numbers") {
        val out = temp()
        PdfOps.numberPages(plain(doc), out)
        done("Page numbers added", "Saved as a new file. Your original is unchanged.", listOf(library.add(out, "${doc.name} numbered", doc.folderId)))
    }

    /** Reads text straight from a picture, without making a PDF first. */
    fun readPhoto() { photoFor = TEXT; requestQueue.trySend(Request.PickPhoto) }

    private fun merge(docs: List<Doc>) = work("Merging") {
        val out = temp()
        PdfOps.merge(docs.map(::plain), out)
        val doc = library.add(out, "${docs.first().name} merged", docs.first().folderId)
        done("Merged ${docs.size} files", pages(doc.pages), listOf(doc))
    }

    fun splitEvery(doc: Doc) = work("Splitting") {
        val made = (0 until doc.realPages()).map { i ->
            progress("Splitting", i, doc.realPages())
            val out = temp()
            PdfOps.arrange(plain(doc), listOf(PageEdit(i)), out)
            library.add(out, "${doc.name} p${i + 1}", doc.folderId)
        }
        done("Split into ${made.size} files", "One PDF per page.", made)
    }

    fun extract(doc: Doc, pages: List<Int>) = work("Extracting") {
        val out = temp()
        PdfOps.arrange(plain(doc), pages.map { PageEdit(it) }, out)
        val made = library.add(out, "${doc.name} extract", doc.folderId)
        done("Pages extracted", pages(made.pages), listOf(made))
    }

    fun compress(doc: Doc, maxSide: Int, quality: Int) = work("Compressing") {
        val out = temp()
        if (!PdfOps.compress(plain(doc), maxSide, quality, out)) {
            out.delete()
            throw UserError("This PDF is already as small as this setting can make it.")
        }
        val made = library.add(out, "${doc.name} small", doc.folderId)
        val saving = 100 - made.size * 100 / doc.size.coerceAtLeast(1)
        done("$saving% smaller", "${size(doc.size)} down to ${size(made.size)}", listOf(made))
    }

    fun lock(doc: Doc, password: String) = work("Locking") {
        val out = temp()
        PdfOps.lock(plain(doc), password, out)
        // The document may be on screen, so it stays readable until the user leaves it.
        library.file(doc.id).copyTo(File(openDir.apply { mkdirs() }, "${doc.id}.pdf"), overwrite = true)
        passwords[doc.id] = password
        library.replace(doc.id, out)
        done("PDF locked", "It needs the password to open, here and in any other app.", listOf(library.doc(doc.id)!!))
    }

    fun watermark(doc: Doc, text: String, opacity: Float, color: Int, tiled: Boolean) = work("Adding watermark") {
        val out = temp()
        PdfOps.watermark(plain(doc), text.trim(), opacity, color, tiled, out)
        done("Watermark added", "Your original is unchanged.", listOf(library.add(out, "${doc.name} marked", doc.folderId)))
    }

    fun enhance(doc: Doc, filter: Filter) = repaint(doc, "Enhancing", "enhanced") { ImageOps.filter(it, filter) }

    /** Offered after a scan, so the Pro check comes when the user says yes. */
    fun digitalAfterScan(doc: Doc) = gate(Tool.DIGITAL) { digital(doc) }

    /** Retypes the printed words of a scan and keeps the rest as pictures. */
    fun digital(doc: Doc) = work("Making digital copy") {
        val out = temp()
        val words = Digital(getApplication<Application>().assets).convert(plain(doc), out) { i, n -> progress("Making digital copy", i, n) }
        if (words == 0) { out.delete(); throw UserError("No clear printed text found. Try Enhance scan instead.") }
        val made = library.add(out, "${doc.name} digital", doc.folderId)
        done("Digital copy ready", "$words words are now real text. Your scan is unchanged.", listOf(made))
    }

    fun removeInk(doc: Doc) = repaint(doc, "Removing handwriting", "clean", ImageOps::removeInk)
    fun removeMarks(doc: Doc) = repaint(doc, "Removing watermark", "clean", ImageOps::removeFaintMarks)

    private fun repaint(doc: Doc, label: String, suffix: String, filter: (Bitmap) -> Bitmap) = work(label) {
        val out = temp()
        PdfOps.repaint(plain(doc), out, { i, n -> progress(label, i, n) }, filter)
        done("All done", "Saved as a new file. Your original is unchanged.", listOf(library.add(out, "${doc.name} $suffix", doc.folderId)))
    }

    private fun recognise(doc: Doc): List<String> = PageRenderer(plain(doc)).use { r ->
        List(r.pageCount) { i -> progress("Reading text", i, r.pageCount); Ocr.read(r.render(i, 2000)) }
    }.also { if (it.all(String::isBlank)) throw UserError("No text found. Try a sharper scan with more light.") }

    private fun readText(doc: Doc) = work("Reading text") {
        val text = recognise(doc)
        withContext(Dispatchers.Main) { open(Screen.TextResult(doc.name, text)) }
    }

    private fun toWord(doc: Doc) = work("Converting to Word") {
        shareWord(doc.name, recognise(doc))
    }

    fun shareWordFile(name: String, pages: List<String>) = work("Converting to Word") { shareWord(name, pages) }

    private fun shareWord(name: String, pages: List<String>) {
        val file = shareFile(name, "docx")
        Ocr.writeDocx(pages, file)
        send(listOf(file), "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    }

    private fun toImages(doc: Doc) = work("Saving pictures") {
        PageRenderer(plain(doc)).use { r ->
            val files = List(r.pageCount) { i ->
                progress("Saving pictures", i, r.pageCount)
                shareFile("${doc.name} ${i + 1}", "jpg").also { f -> ImageOps.saveJpeg(r.render(i, 2000), f, 92) }
            }
            if (Build.VERSION.SDK_INT >= 29) {
                files.forEach(::saveToGallery)
                say(if (files.size == 1) "Picture saved to your gallery" else "${files.size} pictures saved to your gallery")
            }
            send(files, "image/jpeg")
        }
    }

    private fun saveToGallery(file: File) {
        if (Build.VERSION.SDK_INT < 29) return
        val resolver = getApplication<Application>().contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/X Scanner")
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Gallery refused the picture")
        resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    // ---- page editing ---------------------------------------------------------------------

    fun arrange(doc: Doc, pages: List<PageEdit>) = work("Saving pages") {
        val out = temp()
        PdfOps.arrange(plain(doc), pages, out)
        replace(doc, out)
        withContext(Dispatchers.Main) { back() }
        say("Pages saved")
    }

    fun sign(doc: Doc, page: Int, signature: Bitmap, x: Float, y: Float, w: Float, h: Float, isPicture: Boolean = false) = work("Saving") {
        val out = temp()
        PdfOps.stamp(plain(doc), page, signature, x, y, w, h, out)
        val made = library.add(out, "${doc.name} ${if (isPicture) "edited" else "signed"}", doc.folderId)
        withContext(Dispatchers.Main) { back() }
        done(if (isPicture) "Image added" else "Signed", "Saved as a new file. Your original is unchanged.", listOf(made))
    }

    fun annotate(doc: Doc, marks: List<Mark>) = work("Saving changes") {
        val out = temp()
        PdfOps.annotate(plain(doc), marks, out)
        val made = library.add(out, "${doc.name} edited", doc.folderId)
        withContext(Dispatchers.Main) { back() }
        val hid = marks.any { it is Mark.Hide }
        done("Changes saved", if (hid) "What you covered is gone from the new file. Your original still has it." else "Saved as a new file. Your original is unchanged.", listOf(made))
    }

    /** Overwrites a document. A locked one stays locked with the same password. */
    private fun replace(doc: Doc, pdf: File) {
        val password = passwords[doc.id]
        if (doc.locked && password != null) {
            val locked = temp()
            PdfOps.lock(pdf, password, locked)
            library.replace(doc.id, locked)
            pdf.copyTo(File(openDir, "${doc.id}.pdf"), overwrite = true)
            pdf.delete()
        } else {
            library.replace(doc.id, pdf)
        }
    }

    // ---- scanning and importing -----------------------------------------------------------

    fun scan(tool: Tool = Tool.SCAN_DOC, into: Doc? = null, folderId: String? = null) {
        scanTool = tool
        appendTo = into?.id
        folderFor = folderId
        if (tool == Tool.BOOK || tool == Tool.MANY) {
            if (book.pages.value > 0) sheet = Sheet.UnfinishedBook else open(Screen.Book(spread = tool == Tool.BOOK))
            return
        }
        batch = emptyList()
        clear(batchDir)
        requestQueue.trySend(Request.Scan(pageLimit))
    }

    private val pageLimit get() = when (scanTool) { Tool.ID_CARD -> 2; Tool.PASSPORT, Tool.ONE_PAGE -> 1; else -> 100 }

    /** The filter that suits what is being scanned, or null to leave pictures alone. */
    val scanFilter: Filter? get() = when (scanTool) { Tool.RECEIPT -> Filter.GRAY; Tool.WHITEBOARD -> Filter.MAGIC; else -> settings.scanColor.filter }

    /** Pages from the document scanner. */
    fun scanned(uris: List<Uri>) = work("Saving scan") {
        if (uris.isEmpty()) return@work
        val resolver = getApplication<Application>().contentResolver
        val filter = scanFilter
        savePages(uris.mapIndexed { i, uri ->
            progress("Saving scan", i, uris.size)
            temp("jpg").also { f ->
                (resolver.openInputStream(uri) ?: throw IOException("Scan is gone")).use { input -> f.outputStream().use(input::copyTo) }
                if (filter != null) ImageOps.saveJpeg(ImageOps.filter(ImageOps.decode(resolver, Uri.fromFile(f), 3000), filter), f, 92)
            }
        })
    }

    /** Brings a picture down to the size chosen in Settings. */
    private fun shrink(jpeg: File) {
        val quality = settings.quality
        val side = quality.maxSide ?: return
        ImageOps.saveJpeg(ImageOps.decode(getApplication<Application>().contentResolver, Uri.fromFile(jpeg), side), jpeg, quality.jpeg)
    }

    private suspend fun savePages(jpegs: List<File>) {
        val tool = scanTool
        val target = appendTo?.let(library::doc)
        val folder = folderFor
        appendTo = null
        folderFor = null
        batch = emptyList()
        val out = temp()
        jpegs.forEach(::shrink)
        when (tool) {
            Tool.ID_CARD -> PdfOps.cardSheet(jpegs, 85.6f, out)
            Tool.PASSPORT -> PdfOps.cardSheet(jpegs, 125f, out)
            Tool.RECEIPT -> PdfOps.fromImages(jpegs, PageSize.AUTO, out) // Receipts are long and narrow.
            else -> PdfOps.fromImages(jpegs, settings.pageSize, out)
        }
        jpegs.forEach { it.delete() }
        if (target != null) {
            val merged = temp()
            PdfOps.merge(listOf(plain(target), out), merged)
            out.delete()
            replace(target, merged)
            say("Pages added")
            return
        }
        val name = when (tool) { Tool.ID_CARD -> "ID card"; Tool.PASSPORT -> "Passport"; Tool.RECEIPT -> "Receipt"; Tool.WHITEBOARD -> "Whiteboard"; else -> "Scan" }
        val doc = library.add(out, settings.nameStyle.name(name), folder)
        withContext(Dispatchers.Main) { open(Screen.Viewer(doc.id)) }
        if (tool == Tool.SCAN_TEXT) {
            val text = recognise(doc)
            withContext(Dispatchers.Main) { open(Screen.TextResult(doc.name, text)) }
        } else if (settings.offerDigital && tool in listOf(Tool.SCAN_DOC, Tool.ONE_PAGE)) withContext(Dispatchers.Main) { sheet = Sheet.Options(Tool.DIGITAL, doc, offered = true) }
    }

    /** Used when Google's document scanner isn't available: one photo at a time, corners set by hand. */
    fun photoForCrop(photo: File) = open(Screen.Crop(photo))

    /** Pages already taken in this scan, and whether there is room for another after the current one. */
    val pagesTaken get() = batch.size
    val canTakeMore get() = batch.size + 1 < pageLimit

    /** [another] opens the camera again for the next page; otherwise every page so far becomes one PDF. */
    fun cropped(photo: File, corners: List<PointF>, filter: Filter?, another: Boolean = false) = work("Saving scan") {
        val source = ImageOps.decode(getApplication<Application>().contentResolver, Uri.fromFile(photo), 3000)
        val flat = ImageOps.warp(source, corners.map { PointF(it.x * source.width, it.y * source.height) })
        val jpeg = File(batchDir.apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        ImageOps.saveJpeg(if (filter == null) flat else ImageOps.filter(flat, filter), jpeg)
        photo.delete()
        val taken = batch + jpeg.path
        withContext(Dispatchers.Main) { stack.removeAll { it is Screen.Crop } }
        if (another) {
            batch = taken
            requestQueue.trySend(Request.Camera)
        } else savePages(taken.map(::File))
    }

    fun takePhoto() { requestQueue.trySend(Request.Camera) }

    /** The camera was closed without a photo. */
    fun cameraClosed() { if (batch.isNotEmpty()) finishBatch() }

    private fun finishBatch() {
        stack.removeAll { it is Screen.Crop }
        val taken = batch.map(::File).filter { it.exists() }
        batch = emptyList()
        if (taken.isNotEmpty()) work("Saving scan") { savePages(taken) }
    }

    fun imagesPicked(uris: List<Uri>) = work("Creating PDF") {
        if (uris.isEmpty()) return@work
        val resolver = getApplication<Application>().contentResolver
        val jpegs = uris.mapIndexed { i, uri ->
            progress("Creating PDF", i, uris.size)
            temp("jpg").also { f -> ImageOps.decode(resolver, uri, 2600).let { ImageOps.saveJpeg(it, f); it.recycle() } }
        }
        scanTool = Tool.IMAGE_TO_PDF
        savePages(jpegs)
    }

    fun addImages(doc: Doc) { appendTo = doc.id; folderFor = null; requestQueue.trySend(Request.PickImages) }

    fun photoPicked(uri: Uri?) = work("Opening photo") {
        val target = photoFor
        photoFor = null
        if (uri == null) return@work
        if (target == TEXT) {
            busy = "Reading text"
            val text = Ocr.read(ImageOps.decode(getApplication<Application>().contentResolver, uri, 2600))
            if (text.isBlank()) throw UserError("No text found. Try a sharper picture with more light.")
            withContext(Dispatchers.Main) { leavePicker(); open(Screen.TextResult("Text from photo", listOf(text))) }
            return@work
        }
        val file = temp("jpg")
        ImageOps.saveJpeg(ImageOps.decode(getApplication<Application>().contentResolver, uri, 2400), file, 95)
        withContext(Dispatchers.Main) { open(if (target != null) Screen.PlaceImage(target, file) else Screen.IdPhoto(file)) }
    }

    fun idPhoto(crop: Bitmap, widthMm: Float, heightMm: Float) = work("Making photo sheet") {
        val jpeg = temp("jpg")
        ImageOps.saveJpeg(crop, jpeg, 95)
        val out = temp()
        val copies = PdfOps.photoSheet(jpeg, widthMm, heightMm, out)
        jpeg.delete()
        val doc = library.add(out, "ID photo ${widthMm.toInt()}x${heightMm.toInt()} mm")
        withContext(Dispatchers.Main) { back() }
        done("Photo sheet ready", "$copies photos on a 4 x 6 inch print. Print at 100% size.", listOf(doc))
    }

    fun importPdfs() { requestQueue.trySend(Request.PickPdfs) }

    fun pdfsPicked(uris: List<Uri>, openWhenDone: Boolean = false) = work("Importing") {
        val resolver = getApplication<Application>().contentResolver
        val folder = (stack.lastOrNull() as? Screen.FolderView)?.folderId
        var failed = 0
        val added = uris.mapNotNull { uri ->
            val file = temp()
            try {
                (resolver.openInputStream(uri) ?: throw IOException("No stream")).use { i -> file.outputStream().use(i::copyTo) }
                library.add(file, displayName(uri), folder)
            } catch (e: Exception) {
                Log.w(TAG, "Import failed", e)
                file.delete()
                failed++
                null
            }
        }
        if (failed > 0) say(if (uris.size == 1) "That file isn't a PDF this app can read" else "$failed of ${uris.size} files couldn't be read")
        else if (added.isNotEmpty() && !openWhenDone) say(if (added.size == 1) "File imported" else "${added.size} files imported")
        if (openWhenDone && added.size == 1) withContext(Dispatchers.Main) { openDoc(added.first()) }
    }

    private fun displayName(uri: Uri): String {
        val name = getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment ?: "Imported"
        return name.removeSuffix(".pdf").removeSuffix(".PDF")
    }

    /** A file opened or shared from another app. */
    fun incoming(intent: Intent) {
        // Any app can send this, so nothing in it is trusted to be well formed.
        try { receive(intent) } catch (e: RuntimeException) { Log.w(TAG, "Unusable intent", e); say("That file couldn't be opened") }
    }

    private fun receive(intent: Intent) {
        @Suppress("DEPRECATION")
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> return
        }.filter { it.scheme == "content" } // Never follow file:// links into our own storage.
            // Android also accepts "0@" and the like in front of the name.
            .filterNot { it.authority.orEmpty().substringAfterLast('@') == "${BuildConfig.APPLICATION_ID}.files" }
        if (uris.isEmpty()) return
        val resolver = getApplication<Application>().contentResolver
        val (images, pdfs) = uris.partition { (resolver.getType(it) ?: intent.type).orEmpty().startsWith("image/") }
        if (images.isNotEmpty() && pdfs.isNotEmpty()) return say("Share pictures and PDFs separately")
        if (pdfs.isNotEmpty()) return pdfsPicked(pdfs, openWhenDone = true)
        appendTo = null
        folderFor = null
        imagesPicked(images)
    }

    // ---- sharing --------------------------------------------------------------------------

    fun share(docs: List<Doc>) = work("Preparing") {
        send(docs.map { d -> shareFile(d.name, "pdf").also { library.file(d.id).copyTo(it, overwrite = true) } }, "application/pdf")
    }

    fun browse(url: String) { requestQueue.trySend(Request.Start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))) }

    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        requestQueue.trySend(Request.Start(Intent.createChooser(intent, null)))
    }

    private fun send(files: List<File>, type: String) {
        val app = getApplication<Application>()
        val uris = ArrayList(files.map { FileProvider.getUriForFile(app, "${BuildConfig.APPLICATION_ID}.files", it) })
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = android.content.ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
        requestQueue.trySend(Request.Start(Intent.createChooser(intent, null)))
    }

    fun saveCopy(doc: Doc) { savingDoc = doc.id; requestQueue.trySend(Request.SaveCopy("${safeName(doc.name)}.pdf")) }

    fun copyLocationPicked(uri: Uri?) = work("Saving") {
        val id = savingDoc
        savingDoc = null
        if (uri == null || id == null) return@work
        val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No stream")
        out.use { o -> library.file(id).inputStream().use { it.copyTo(o) } }
        say("Copy saved")
    }

    fun backUp() {
        if (state.value.docs.isEmpty()) return say("Nothing to back up yet")
        requestQueue.trySend(Request.SaveBackup("X Scanner ${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.zip"))
    }

    fun backupLocationPicked(uri: Uri?) = work("Backing up") {
        if (uri == null) return@work
        val (docs, folders) = state.value
        val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No stream")
        val names = HashSet<String>()
        ZipOutputStream(out.buffered()).use { zip ->
            docs.forEachIndexed { i, doc ->
                progress("Backing up", i, docs.size)
                val folder = folders.find { it.id == doc.folderId }?.let { "${safeName(it.name)}/" }.orEmpty()
                val base = folder + safeName(doc.name)
                val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { names.add(it.lowercase()) }
                zip.putNextEntry(ZipEntry("$name.pdf"))
                library.file(doc.id).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        say(if (docs.size == 1) "1 file backed up" else "${docs.size} files backed up")
    }

    // ---- library --------------------------------------------------------------------------

    fun rename(doc: Doc, name: String) = quietly { library.update(doc.id) { it.copy(name = name.trim()) } }
    fun toggleFavorite(doc: Doc) = quietly { library.update(doc.id) { it.copy(favorite = !it.favorite) } }
    fun move(docs: List<Doc>, folderId: String?) = quietly { docs.forEach { d -> library.update(d.id) { it.copy(folderId = folderId) } } }
    fun delete(docs: List<Doc>) = quietly { library.delete(docs.mapTo(HashSet()) { it.id }) }
    fun saveFolder(folder: Folder?, name: String, color: Int) = quietly {
        library.saveFolder(folder?.copy(name = name.trim(), color = color) ?: Folder(UUID.randomUUID().toString(), name.trim(), color, System.currentTimeMillis()))
    }
    fun deleteFolder(folder: Folder) = quietly { library.deleteFolder(folder.id) }
    fun thumb(doc: Doc) = library.thumb(doc.id)

    /** The readable file behind a document: the decrypted copy if it is locked. */
    fun plain(doc: Doc): File = if (doc.locked) File(openDir, "${doc.id}.pdf") else library.file(doc.id)

    private fun Doc.realPages() = if (locked) PdfOps.pageCountOrNull(plain(this)) ?: 0 else pages

    /** Runs [then] once every locked document in [docs] has been opened with its password. */
    private fun withOpen(docs: List<Doc>, then: () -> Unit) {
        val shut = docs.firstOrNull { it.locked && !plain(it).exists() } ?: return then()
        sheet = Sheet.Password(shut) { withOpen(docs, then) }
    }

    fun tryPassword(request: Sheet.Password, password: String) = work("Opening") {
        openDir.mkdirs()
        val ok = PdfOps.unlock(library.file(request.doc.id), password, File(openDir, "${request.doc.id}.pdf"))
        withContext(Dispatchers.Main) {
            if (ok) {
                passwords[request.doc.id] = password
                sheet = null
                busy = null
                request.then()
            } else {
                sheet = request.copy(wrong = true)
            }
        }
    }

    // ---- plumbing -------------------------------------------------------------------------

    private fun work(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        val job = viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: UserError) {
                say(e.message!!)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                Log.e(TAG, "$label failed", e)
                say("This file is too big for the memory on this phone.")
            } catch (e: Exception) {
                Log.e(TAG, "$label failed", e)
                say("$label didn't work. Your files are unchanged.")
            }
        }
        current = job
        job.invokeOnCompletion { viewModelScope.launch(Dispatchers.Main.immediate) { if (current === job) busy = null } }
    }

    private var current: kotlinx.coroutines.Job? = null

    private fun quietly(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try { block() } catch (e: Exception) { Log.e(TAG, "Save failed", e); say("Couldn't save the change. Is storage full?") }
        }
    }

    private suspend fun done(title: String, detail: String, docs: List<Doc>) = withContext(Dispatchers.Main) { sheet = Sheet.Done(title, detail, docs) }
    private fun progress(label: String, i: Int, n: Int) { if (n > 1) busy = "$label ${i + 1} of $n" }
    private fun temp(ext: String = "pdf") = File(PdfOps.tempDir.apply { mkdirs() }, "${UUID.randomUUID()}.$ext")
    private fun shareFile(name: String, ext: String) = File(File(cache, "share/${UUID.randomUUID()}").apply { mkdirs() }, "${safeName(name)}.$ext")
    private fun safeName(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(100).ifBlank { "Document" }
    private fun clear(dir: File) { dir.listFiles()?.forEach { it.deleteRecursively() } }

    private companion object { const val TAG = "XScanner"; const val TEXT = "text"; const val LOCK_AFTER_MS = 60_000L }
}

fun pages(n: Int) = if (n == 1) "1 page" else "$n pages"

fun size(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.getDefault(), "%.1f MB", bytes / 1048576.0)
}

/** Parses "1-3, 5" into zero-based page numbers, or returns null if it isn't valid for [count] pages. */
fun parsePages(text: String, count: Int): List<Int>? {
    val parts = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty()) return null
    return parts.flatMap { part ->
        val ends = part.split('-').map { it.trim().toIntOrNull() ?: return null }
        val (a, b) = when (ends.size) { 1 -> ends[0] to ends[0]; 2 -> ends[0] to ends[1]; else -> return null }
        if (a < 1 || b > count || a > b) return null
        (a - 1 until b).toList()
    }
}
