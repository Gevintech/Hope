package com.xscanner.app.data

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import com.xscanner.app.pdf.PageRenderer
import com.xscanner.app.pdf.PdfOps
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Doc(
    val id: String,
    val name: String,
    val folderId: String?,
    val created: Long,
    val modified: Long,
    val pages: Int,
    val size: Long,
    val favorite: Boolean = false,
    val locked: Boolean = false,
)

data class Folder(val id: String, val name: String, val color: Int, val created: Long)

data class LibraryState(val docs: List<Doc> = emptyList(), val folders: List<Folder> = emptyList())

/**
 * Every document is one PDF in app-private storage, indexed by a small JSON file.
 * Methods touch the disk: call them off the main thread.
 */
class Library(context: Context) {
    private val docsDir = File(context.filesDir, "docs").apply { mkdirs() }
    private val thumbsDir = File(context.filesDir, "thumbs").apply { mkdirs() }
    private val index = AtomicFile(File(context.filesDir, "library.json"))

    private val _state = MutableStateFlow(load())
    val state: StateFlow<LibraryState> = _state

    fun file(id: String) = File(docsDir, "$id.pdf")
    fun thumb(id: String) = File(thumbsDir, "$id.jpg")
    fun doc(id: String) = _state.value.docs.find { it.id == id }

    /** Moves [pdf] into the library. */
    @Synchronized
    fun add(pdf: File, name: String, folderId: String? = null): Doc {
        val id = UUID.randomUUID().toString()
        moveInto(pdf, file(id))
        val now = System.currentTimeMillis()
        val doc = describe(Doc(id, uniqueName(name), folderId, now, now, 0, 0))
        commit { copy(docs = docs + doc) }
        return doc
    }

    /** Swaps the contents of a document for [pdf], keeping its name, folder and star. */
    @Synchronized
    fun replace(id: String, pdf: File) {
        val old = doc(id) ?: return
        moveInto(pdf, file(id))
        val updated = describe(old.copy(modified = System.currentTimeMillis()))
        update(id) { updated.copy(name = it.name, folderId = it.folderId, favorite = it.favorite) }
    }

    @Synchronized
    fun update(id: String, change: (Doc) -> Doc) = commit { copy(docs = docs.map { if (it.id == id) change(it) else it }) }

    @Synchronized
    fun delete(ids: Set<String>) {
        commit { copy(docs = docs.filterNot { it.id in ids }) }
        ids.forEach { file(it).delete(); thumb(it).delete() }
    }

    @Synchronized
    fun saveFolder(folder: Folder) = commit {
        copy(folders = if (folders.any { it.id == folder.id }) folders.map { if (it.id == folder.id) folder else it } else folders + folder)
    }

    /** Removes the folder only; its documents move back to "All files". */
    @Synchronized
    fun deleteFolder(id: String) = commit {
        copy(folders = folders.filterNot { it.id == id }, docs = docs.map { if (it.folderId == id) it.copy(folderId = null) else it })
    }

    private fun describe(doc: Doc): Doc {
        val file = file(doc.id)
        val pages = PdfOps.pageCountOrNull(file)
        thumb(doc.id).delete()
        if (pages != null) runCatching {
            PageRenderer(file).use { r ->
                val bitmap = r.render(0, 360)
                thumb(doc.id).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            }
        }
        return doc.copy(pages = pages ?: 0, size = file.length(), locked = pages == null)
    }

    private fun uniqueName(name: String): String {
        val clean = name.trim().ifEmpty { "Untitled" }
        val taken = _state.value.docs.mapTo(HashSet()) { it.name }
        if (clean !in taken) return clean
        return generateSequence(2) { it + 1 }.map { "$clean ($it)" }.first { it !in taken }
    }

    private fun moveInto(from: File, to: File) {
        if (!from.renameTo(to)) {
            from.copyTo(to, overwrite = true)
            from.delete()
        }
    }

    private fun commit(change: LibraryState.() -> LibraryState) {
        val next = _state.value.change()
        save(next)
        _state.value = next
    }

    private fun save(s: LibraryState) {
        val json = JSONObject()
            .put("docs", JSONArray(s.docs.map {
                JSONObject().put("id", it.id).put("name", it.name).putOpt("folder", it.folderId)
                    .put("created", it.created).put("modified", it.modified).put("pages", it.pages)
                    .put("size", it.size).put("favorite", it.favorite).put("locked", it.locked)
            }))
            .put("folders", JSONArray(s.folders.map {
                JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("created", it.created)
            }))
        val out = index.startWrite()
        try {
            out.write(json.toString().toByteArray())
            index.finishWrite(out)
        } catch (e: Exception) {
            index.failWrite(out)
            throw e
        }
    }

    private fun load(): LibraryState {
        // Runs while the app starts, so a damaged index must lead to recovery and never to a crash.
        return runCatching { read(JSONObject(String(index.readFully()))) }.getOrElse { recover() }
    }

    private fun read(json: JSONObject) = LibraryState(
            docs = json.getJSONArray("docs").objects().map {
                Doc(
                    it.getString("id"), it.getString("name"), it.optString("folder").ifEmpty { null },
                    it.getLong("created"), it.getLong("modified"), it.getInt("pages"), it.getLong("size"),
                    it.getBoolean("favorite"), it.getBoolean("locked"),
                )
            }.filter { file(it.id).exists() },
            folders = json.getJSONArray("folders").objects().map {
                Folder(it.getString("id"), it.getString("name"), it.getInt("color"), it.getLong("created"))
            },
        )

    /** If the index is missing or unreadable, list whatever PDFs are on disk rather than losing them. */
    private fun recover() = LibraryState(docs = docsDir.listFiles { f -> f.extension == "pdf" }.orEmpty().map {
        val (pages, locked) = runCatching { PdfOps.pageCountOrNull(it).let { n -> n to (n == null) } }.getOrDefault(0 to false)
        Doc(it.nameWithoutExtension, "Recovered ${it.nameWithoutExtension.take(4)}", null, it.lastModified(), it.lastModified(),
            pages ?: 0, it.length(), locked = locked)
    })

    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
}
