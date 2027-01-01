package com.xscanner.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xscanner.app.ads.Rewards
import com.xscanner.app.ads.days
import com.xscanner.app.ads.samplePlans
import com.xscanner.app.ads.saving
import com.xscanner.app.data.BookOptions
import com.xscanner.app.data.Doc
import com.xscanner.app.pdf.ImageOps
import com.xscanner.app.pdf.PageRenderer
import com.xscanner.app.pdf.PageSize
import com.xscanner.app.ui.terms
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Date
import java.util.zip.ZipFile

/** Scan choices and settings, driven through the view model as the screens do it. */
@RunWith(AndroidJUnit4::class)
class OptionsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as XApp
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val before = app.library.state.value.docs.map { it.id }.toSet()
    private lateinit var vm: AppViewModel
    private val made: List<Doc> get() = app.library.state.value.docs.filter { it.id !in before }
    private val corners = listOf(PointF(0f, 0f), PointF(1f, 0f), PointF(1f, 1f), PointF(0f, 1f))

    @Before fun start() { prefs.edit().clear().commit(); main { vm = AppViewModel(app, SavedStateHandle()) } }
    @After fun clean() { app.library.delete(made.map { it.id }.toSet()); prefs.edit().clear().commit() }

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun step(block: () -> Unit) {
        main(block)
        val end = System.currentTimeMillis() + 240_000
        do { Thread.sleep(100); var busy = false; main { busy = vm.busy != null } } while (busy && System.currentTimeMillis() < end)
    }

    private fun photo(color: Int = Color.RED) = File(app.cacheDir, "test${System.nanoTime()}.jpg").also { f ->
        val b = Bitmap.createBitmap(1800, 2400, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(Color.WHITE); drawRect(300f, 300f, 1500f, 1500f, Paint().apply { this.color = color }) }
        ImageOps.saveJpeg(b, f, 95)
    }

    @Test fun startsLightAndRemembersChoices() {
        assertEquals(Theme.LIGHT, vm.settings.theme)
        assertTrue(vm.settings.scanMenu)
        main { vm.settings.theme = Theme.DARK; vm.settings.pageSize = PageSize.A4; vm.settings.scanMenu = false }
        val again = Settings(app)
        assertEquals(listOf(Theme.DARK, PageSize.A4, false), listOf(again.theme, again.pageSize, again.scanMenu))
    }

    @Test fun pageSizeFromOlderVersionIsKept() {
        prefs.edit().putInt("pageSize", PageSize.LETTER.ordinal).commit()
        assertEquals(PageSize.LETTER, Settings(app).pageSize)
    }

    @Test fun photosTakenOneByOneBecomeOnePdf() {
        main { vm.scan() }
        step { vm.cropped(photo(), corners, null, another = true) }
        step { vm.cropped(photo(), corners, null, another = true) }
        assertEquals(0, made.size)
        step { vm.cropped(photo(), corners, null) }
        assertEquals(listOf(3), made.map { it.pages })
    }

    @Test fun closingTheCameraKeepsPagesTaken() {
        main { vm.scan() }
        step { vm.cropped(photo(), corners, null, another = true) }
        step { vm.cameraClosed() }
        assertEquals(listOf(1), made.map { it.pages })
    }

    @Test fun idCardStopsAtTwoSides() {
        main { vm.scan(Tool.ID_CARD); assertTrue(vm.canTakeMore) }
        step { vm.cropped(photo(), corners, null, another = true) }
        main { assertEquals(false, vm.canTakeMore) }
    }

    @Test fun receiptIsGrayAndNamed() {
        main { vm.scan(Tool.RECEIPT) }
        step { vm.scanned(listOf(Uri.fromFile(photo()))) }
        val doc = made.single()
        assertTrue(doc.name, doc.name.startsWith("Receipt"))
        val pixel = PageRenderer(app.library.file(doc.id)).use { it.render(0, 600) }.let { it.getPixel(it.width / 3, it.height / 3) }
        assertTrue(Integer.toHexString(pixel), Color.red(pixel) - Color.green(pixel) in -12..12)
    }

    @Test fun smallQualityMakesSmallerFiles() {
        main { vm.scan() }
        step { vm.scanned(listOf(Uri.fromFile(photo()))) }
        val best = made.single()
        main { vm.settings.quality = Quality.SMALL; vm.scan() }
        step { vm.scanned(listOf(Uri.fromFile(photo()))) }
        val small = made.single { it.id != best.id }
        assertTrue("${small.size} < ${best.size}", small.size < best.size)
    }

    @Test fun backupHoldsEveryFile() {
        main { vm.scan() }
        step { vm.scanned(listOf(Uri.fromFile(photo()))) }
        val zip = File(app.cacheDir, "test.zip")
        step { vm.backupLocationPicked(Uri.fromFile(zip)) }
        ZipFile(zip).use { z ->
            assertEquals(app.library.state.value.docs.size, z.size())
            val entry = z.entries().toList().single { it.name.contains(made.single().name) }
            assertEquals("%PDF", String(z.getInputStream(entry).use { it.readBytes() }, 0, 4))
        }
    }

    @Test fun namesFollowTheChosenStyle() {
        val now = Date(1_798_000_000_000)
        assertTrue(NameStyle.DATE_FIRST.name("Scan", now).matches(Regex("""\d{4}-\d\d-\d\d Scan""")))
        assertTrue(NameStyle.DATE.name("Receipt", now).startsWith("Receipt "))
    }

    /** A tall photo, as taken with the top of the phone to the left: its top half is the left page. */
    private fun spread(w: Int = 900, h: Int = 1200) = vm.book.newPhoto().also { f ->
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(Color.BLUE); drawRect(0f, 0f, w.toFloat(), h / 2f, Paint().apply { color = Color.RED }) }
        ImageOps.saveJpeg(b, f, 90)
    }

    @Test fun spreadsBecomeLeftAndRightPages() {
        main { vm.scan(Tool.BOOK); vm.pageTaken(spread(), BookOptions(spread = true, clean = false)) }
        step { vm.finishBook() }
        val doc = made.single()
        assertEquals(2, doc.pages)
        PageRenderer(app.library.file(doc.id)).use { r ->
            val (left, right) = List(2) { i -> r.render(i, 300).let { it.getPixel(it.width / 2, it.height / 2) } }
            assertTrue(Color.red(left) > 200 && Color.blue(left) < 60)
            assertTrue(Color.blue(right) > 200 && Color.red(right) < 60)
        }
        assertEquals(0, vm.book.pages.value)
    }

    @Test fun wholeBookOf300PagesInOneGo() {
        main { vm.scan(Tool.BOOK); repeat(150) { vm.pageTaken(spread(300, 400), BookOptions(spread = true, clean = false)) } }
        assertEquals(300, vm.book.pages.value)
        step { vm.finishBook() }
        assertEquals(300, made.single().pages)
    }

    @Test fun unfinishedBookSurvivesTheAppClosing() {
        main { vm.scan(Tool.BOOK); repeat(3) { vm.pageTaken(spread(), BookOptions(spread = true, clean = true)) }; vm.book.undo() }
        lateinit var next: AppViewModel
        main { next = AppViewModel(app, SavedStateHandle()) }
        assertEquals(4, next.book.pages.value)
        assertEquals(Sheet.UnfinishedBook, next.sheet)
        main { next.discardBook() }
        assertEquals(0, com.xscanner.app.data.BookScan(app).pages.value)
    }

    @Test fun trialLengthsAndSavings() {
        assertEquals(listOf(5, 7, 30), listOf("P5D", "P1W", "P1M").map(::days))
        val (yearly, monthly) = samplePlans()
        assertEquals(54, saving(monthly, yearly))
        assertEquals(0, saving(null, yearly))
        assertTrue("0.00" in yearly.nothing && "5 days" in yearly.terms() && "every year" in yearly.terms())
        assertTrue("0.00" !in monthly.terms() && "every month" in monthly.terms())
    }

    @Test fun trialIsOfferedOnceFromTheSecondStart() {
        main { vm.suggestTrial() }
        assertEquals(null, vm.stack.lastOrNull())
        main { vm = AppViewModel(app, SavedStateHandle()); vm.suggestTrial() }
        assertEquals(Screen.Premium, vm.stack.lastOrNull())
        main { vm = AppViewModel(app, SavedStateHandle()); vm.suggestTrial() }
        assertEquals(null, vm.stack.lastOrNull())
    }

    @Test fun proToolsAskFirstAndOpenAfterAnAd() {
        val rewards = app.getSharedPreferences("rewards", Context.MODE_PRIVATE)
        rewards.edit().clear().commit()
        val locked = Rewards(app)
        assertTrue(!locked.isPro)
        rewards.edit().putLong("proUntil", System.currentTimeMillis() + 29 * 60_000L).commit()
        assertTrue(Rewards(app).isPro)
        rewards.edit().putLong("proUntil", System.currentTimeMillis() + 90 * 60_000L).commit()
        assertTrue("a clock moved back must not open tools for longer", !Rewards(app).isPro)
        rewards.edit().clear().commit()
    }

    @Test fun oneDamagedPhotoDoesNotLoseTheBook() {
        main { vm.book.discard() }
        repeat(3) { i ->
            val f = vm.book.newPhoto()
            if (i == 1) f.writeBytes(ByteArray(10)) else photo().renameTo(f)
            vm.book.add(f, BookOptions(spread = false, clean = false))
        }
        step { vm.finishBook() }
        assertEquals(2, made.single().pages)
        assertEquals(0, vm.book.pages.value)
    }

    @Test fun damagedLibraryIndexIsRecovered() {
        val root = File(app.cacheDir, "broken").apply { deleteRecursively(); File(this, "docs").mkdirs() }
        val context = object : android.content.ContextWrapper(app) { override fun getFilesDir() = root }
        File(root, "docs/good.pdf").also { f -> com.xscanner.app.pdf.PdfOps.fromImages(listOf(photo()), PageSize.AUTO, f) }
        File(root, "docs/bad.pdf").writeText("not a pdf")
        for (index in listOf("{", "{}", """{"docs":[{"id":"good"}],"folders":[]}""")) {
            File(root, "library.json").writeText(index)
            assertEquals(index, listOf(0, 1), com.xscanner.app.data.Library(context).state.value.docs.map { it.pages }.sorted())
        }
        root.deleteRecursively()
    }

    @Test fun strangeIntentsAreRefused() {
        val uri = Uri.parse("content://nobody.home/1")
        val odd = listOf(
            android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_STREAM, "text"),
            android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_STREAM, android.graphics.Rect()),
            android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, arrayListOf<android.os.Parcelable>(android.graphics.Rect())),
            android.content.Intent(android.content.Intent.ACTION_VIEW, uri), android.content.Intent(android.content.Intent.ACTION_VIEW),
            android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("file:///data/data/com.gevintech.xscanner/files/library.json")),
            android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/png").putExtra(android.content.Intent.EXTRA_STREAM, uri),
        )
        odd.forEach { step { vm.incoming(it) } }
        // The app's own files must not come in this way, however the address is written.
        val own = File(app.cacheDir, "share/own.pdf").apply { parentFile!!.mkdirs() }
        com.xscanner.app.pdf.PdfOps.fromImages(listOf(photo()), PageSize.AUTO, own)
        for (user in listOf("", "0@")) step {
            vm.incoming(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("content://$user${app.packageName}.files/share/own.pdf")))
        }
        assertEquals(0, made.size)
    }

    @Test fun breaksGetAnAdOnlyNowAndThen() {
        var now = 0L
        val pace = com.xscanner.app.ads.AdPace { now }
        assertTrue("never at the first break", !pace.due())
        assertTrue(pace.due())
        pace.shown()
        now += 30_000
        assertTrue(!pace.due())
        assertTrue("too soon after the last ad", !pace.due())
        now += 120_000
        assertTrue(pace.due())
        pace.shown()
        now += 600_000
        assertTrue("never twice in a row", !pace.due())
    }
}
