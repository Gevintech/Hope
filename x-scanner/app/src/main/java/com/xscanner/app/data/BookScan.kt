package com.xscanner.app.data

import android.content.Context
import android.net.Uri
import com.xscanner.app.pdf.Filter
import com.xscanner.app.pdf.ImageOps
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How photos are turned into pages. [spread]: each photo shows two facing pages. */
data class BookOptions(val spread: Boolean, val clean: Boolean)

/**
 * A long scan in progress. Every photo is on disk before the next one is taken, so nothing is
 * lost if the app is closed. A photo waits as `00012-SC.raw` (S: spread, C: clean up) until it
 * has been made into `00012-0.jpg` and, for a spread, `00012-1.jpg`.
 */
class BookScan(private val context: Context) {
    private val dir = File(context.filesDir, "book").apply { mkdirs() }

    /** Page count of each photo, by its number. */
    private val shots = sortedMapOf<Int, Int>()
    private val _pages = MutableStateFlow(0)
    val pages: StateFlow<Int> = _pages

    init {
        dir.listFiles { f -> f.extension == "tmp" }?.forEach { it.delete() }
        all().forEach { f ->
            val n = number(f)
            shots[n] = if (f.extension == "raw") (if (options(f).spread) 2 else 1) else maxOf(shots[n] ?: 0, half(f) + 1)
        }
        count()
    }

    private fun all() = dir.listFiles { f -> f.extension == "raw" || f.extension == "jpg" }.orEmpty().sortedBy { it.name }
    private fun number(f: File) = f.name.substringBefore('-').toInt()
    private fun half(f: File) = f.nameWithoutExtension.substringAfter('-').toInt()
    private fun options(f: File) = f.nameWithoutExtension.substringAfter('-').let { BookOptions('S' in it, 'C' in it) }
    private fun count() { _pages.value = shots.values.sum() }

    /** Where the camera should write its next photo. Hand it to [add] afterwards. */
    fun newPhoto() = File(dir, "${System.nanoTime()}.tmp")

    @Synchronized
    fun add(photo: File, options: BookOptions) {
        val n = (shots.keys.lastOrNull() ?: 0) + 1
        val raw = File(dir, "%05d-%s%s.raw".format(java.util.Locale.US, n, if (options.spread) "S" else "", if (options.clean) "C" else ""))
        if (!photo.renameTo(raw)) throw IOException("Photo couldn't be kept")
        shots[n] = if (options.spread) 2 else 1
        count()
    }

    /** Takes back the last photo. */
    @Synchronized
    fun undo() {
        val n = shots.keys.lastOrNull() ?: return
        shots.remove(n)
        all().filter { number(it) == n }.forEach { it.delete() }
        count()
    }

    @Synchronized
    fun discard() {
        shots.clear()
        dir.listFiles()?.forEach { it.delete() }
        count()
    }

    /** Sets aside the oldest waiting photo when it can't be read, so that it doesn't hold up the rest of the book. */
    @Synchronized
    fun skipUnreadable() {
        val raw = all().firstOrNull { it.extension == "raw" } ?: return
        shots.remove(number(raw))
        raw.delete()
        count()
    }

    fun waiting() = all().count { it.extension == "raw" }

    /** Turns the oldest waiting photo into pages. Returns false when none is left. Call from one thread at a time. */
    fun processNext(): Boolean {
        val raw = all().firstOrNull { it.extension == "raw" } ?: return false
        val options = options(raw)
        val photo = try {
            ImageOps.decode(context.contentResolver, Uri.fromFile(raw), if (options.spread) 3400 else 2600)
        } catch (e: Exception) {
            if (!raw.exists()) return true // Taken back meanwhile.
            throw e
        }
        val inside = ImageOps.trim(photo, MARGIN)
        val pages = if (options.spread) ImageOps.splitSpread(inside) else listOf(inside)
        val done = pages.map { page ->
            File(dir, "${System.nanoTime()}.tmp").also { ImageOps.saveJpeg(if (options.clean) ImageOps.filter(page, Filter.MAGIC) else page, it, 80) }
        }
        synchronized(this) {
            if (raw.exists()) {
                done.forEachIndexed { i, f -> f.renameTo(File(dir, "${raw.name.substringBefore('-')}-$i.jpg")) }
                raw.delete()
            } else done.forEach { it.delete() }
        }
        return true
    }

    fun finished(): List<File> = all().filter { it.extension == "jpg" }

    companion object {
        /** Share of the photo outside the on-screen frame, on each side. */
        const val MARGIN = 0.04f
    }
}
