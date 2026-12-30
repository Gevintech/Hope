package com.xscanner.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

enum class Section(val title: String) { SCAN("Scan"), EDIT("Edit"), ORGANISE("Organize"), PROTECT("Sign and protect"), CONVERT("Convert"), CLEAN("Clean up") }

/** What the user chooses before a tool can run. */
enum class Input { SCANNER, PHOTO, IMAGES, PDF, PDFS }

/** [pro] tools need Premium or a rewarded ad. */
enum class Tool(val label: String, val section: Section, val input: Input, val icon: ImageVector, val tint: Color, val pro: Boolean = false) {
    SCAN_DOC("Scan doc", Section.SCAN, Input.SCANNER, Icons.Rounded.DocumentScanner, Blue),
    BOOK("Full book", Section.SCAN, Input.SCANNER, Icons.AutoMirrored.Rounded.MenuBook, Amber, pro = true),
    MANY("Many pages", Section.SCAN, Input.SCANNER, Icons.Rounded.BurstMode, Red, pro = true),
    ONE_PAGE("Single page", Section.SCAN, Input.SCANNER, Icons.Rounded.Description, Violet),
    ID_CARD("ID card", Section.SCAN, Input.SCANNER, Icons.Rounded.Badge, Green),
    PASSPORT("Passport", Section.SCAN, Input.SCANNER, Icons.Rounded.Public, Cyan),
    RECEIPT("Receipt", Section.SCAN, Input.SCANNER, Icons.Rounded.Receipt, Orange),
    WHITEBOARD("Whiteboard", Section.SCAN, Input.SCANNER, Icons.Rounded.CoPresent, Teal),
    SCAN_TEXT("Scan to text", Section.SCAN, Input.SCANNER, Icons.Rounded.FindInPage, Red, pro = true),
    ID_PHOTO("ID photo", Section.SCAN, Input.PHOTO, Icons.Rounded.AccountBox, Blue),
    OCR("Extract text", Section.SCAN, Input.PDF, Icons.Rounded.TextFields, Violet, pro = true),

    MERGE("Merge PDF", Section.ORGANISE, Input.PDFS, Icons.Rounded.JoinFull, Teal),
    SPLIT("Split PDF", Section.ORGANISE, Input.PDF, Icons.AutoMirrored.Rounded.CallSplit, Violet, pro = true),
    ARRANGE("Reorder pages", Section.ORGANISE, Input.PDF, Icons.Rounded.GridView, Blue),
    COMPRESS("Compress", Section.ORGANISE, Input.PDF, Icons.Rounded.Compress, Red, pro = true),

    ADD_TEXT("Add text", Section.EDIT, Input.PDF, Icons.Rounded.Title, Blue),
    MARKUP("Mark up", Section.EDIT, Input.PDF, Icons.Rounded.BorderColor, Amber),
    HIDE("Hide content", Section.EDIT, Input.PDF, Icons.Rounded.VisibilityOff, Red),
    ADD_IMAGE("Add image", Section.EDIT, Input.PDF, Icons.Rounded.AddPhotoAlternate, Green),
    PAGE_NUMBERS("Page numbers", Section.EDIT, Input.PDF, Icons.Rounded.Pin, Violet, pro = true),

    SIGN("Sign", Section.PROTECT, Input.PDF, Icons.Rounded.Draw, Orange),
    LOCK("Lock PDF", Section.PROTECT, Input.PDF, Icons.Rounded.Lock, Orange),
    UNLOCK("Unlock PDF", Section.PROTECT, Input.PDF, Icons.Rounded.LockOpen, Green),
    WATERMARK("Watermark", Section.PROTECT, Input.PDF, Icons.Rounded.WaterDrop, Blue, pro = true),

    IMAGE_TO_PDF("Image to PDF", Section.CONVERT, Input.IMAGES, Icons.Rounded.PictureAsPdf, Red),
    PDF_TO_IMAGE("PDF to image", Section.CONVERT, Input.PDF, Icons.Rounded.Image, Green, pro = true),
    PDF_TO_WORD("PDF to Word", Section.CONVERT, Input.PDF, Icons.Rounded.Description, Blue, pro = true),

    DIGITAL("Digital copy", Section.CLEAN, Input.PDF, Icons.Rounded.TextFields, Blue, pro = true),
    ENHANCE("Enhance scan", Section.CLEAN, Input.PDF, Icons.Rounded.AutoFixHigh, Violet, pro = true),
    REMOVE_INK("Remove handwriting", Section.CLEAN, Input.PDF, Icons.Rounded.AutoFixNormal, Orange, pro = true),
    REMOVE_MARK("Remove watermark", Section.CLEAN, Input.PDF, Icons.Rounded.FormatColorReset, Cyan, pro = true),
}

private val Blue = Color(0xFF1A7DF5)
private val Green = Color(0xFF17A857)
private val Cyan = Color(0xFF06A6CF)
private val Amber = Color(0xFFE59A00)
private val Violet = Color(0xFF7B5CE0)
private val Teal = Color(0xFF0E9F8C)
private val Red = Color(0xFFE5443B)
private val Orange = Color(0xFFF0761B)
