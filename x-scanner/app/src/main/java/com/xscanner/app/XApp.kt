package com.xscanner.app

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.xscanner.app.ads.Premium
import com.xscanner.app.ads.Rewards
import com.xscanner.app.data.Library
import com.xscanner.app.pdf.PdfOps
import java.io.File

class XApp : Application() {
    val library by lazy { Library(this) }
    val rewards by lazy { Rewards(this) }
    val premium by lazy { Premium(this) }

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(this)
        PdfOps.tempDir = File(cacheDir, "work").apply { mkdirs() }
    }
}
