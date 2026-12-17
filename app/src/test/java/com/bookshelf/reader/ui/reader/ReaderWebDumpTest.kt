package com.bookshelf.reader.ui.reader

import com.bookshelf.reader.ui.ReaderFont
import com.bookshelf.reader.ui.ReaderTheme
import org.junit.Test
import java.io.File

/**
 * Writes the reader's page scripts and styles to build/reader-web so the browser test in
 * tools/fixed-layout-test can load exactly what the app injects into the WebView.
 */
class ReaderWebDumpTest {
    @Test
    fun dumpReaderWebAssets() {
        val dir = File(System.getProperty("readerWebDir") ?: "build/reader-web").apply { mkdirs() }
        val css = buildCss(ReaderTheme.LIGHT, ReaderFont.PUBLISHER, 1.5f, 22, paged = true)
        File(dir, "paged-style.js").writeText(styleJs(css))
        File(dir, "paged.js").writeText(PAGED_JS)
        File(dir, "fixed.js").writeText(FIXED_JS)
        File(dir, "scroll-style.js").writeText(styleJs(buildCss(ReaderTheme.LIGHT, ReaderFont.PUBLISHER, 1.5f, 22, paged = false)))
        File(dir, "scroll.js").writeText(SCROLL_JS)
        File(dir, "viewport.txt").writeText(READER_VIEWPORT)
        println("Reader web assets written to ${dir.absolutePath}")
    }
}
