package com.xscanner.app.pdf

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Ocr {
    /** Recognises text on the device. Blocking; paragraphs are separated by a blank line. */
    fun read(bitmap: Bitmap): String {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return recognizer.use {
            val text = Tasks.await(it.process(InputImage.fromBitmap(bitmap, 0)))
            text.textBlocks
                .sortedWith(compareBy({ b -> (b.boundingBox?.top ?: 0) / 24 }, { b -> b.boundingBox?.left ?: 0 }))
                .joinToString("\n\n") { b -> b.text }
        }
    }

    /** A minimal Word file: one paragraph per block of text and a page break between pages. */
    fun writeDocx(pages: List<String>, out: File) = ZipOutputStream(out.outputStream().buffered()).use { zip ->
        fun entry(name: String, body: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n$body").toByteArray())
            zip.closeEntry()
        }
        entry("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
        entry("_rels/.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
        val body = pages.mapIndexed { i, page ->
            val breakBefore = if (i > 0) "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>" else ""
            breakBefore + page.split("\n\n").joinToString("") { block ->
                val runs = block.split("\n").joinToString("<w:br/>") { "<w:t xml:space=\"preserve\">${escape(it)}</w:t>" }
                "<w:p><w:r>$runs</w:r></w:p>"
            }
        }.joinToString("")
        entry("word/document.xml", """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr/></w:body></w:document>""")
    }

    private fun escape(s: String) = s.filter { it >= ' ' || it == '\t' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
