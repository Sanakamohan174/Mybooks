package com.bookshelf.pdfsplitter

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class SplitterApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
