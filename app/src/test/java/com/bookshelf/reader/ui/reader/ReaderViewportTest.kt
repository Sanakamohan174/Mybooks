package com.bookshelf.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderViewportTest {
    private val meta = "<meta name=\"viewport\" content=\"$READER_VIEWPORT\"/>"

    @Test
    fun addsViewportRightAfterHead() {
        val doc = "<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>T</title></head><body><p>x</p></body></html>"
        val out = withReaderViewport(doc)
        assertTrue(out.contains("<head>$meta<title>"))
    }

    @Test
    fun replacesTheBooksOwnViewport() {
        val doc = "<html><HEAD lang=\"en\">\n<meta content=\"width=1200, height=1600\" name='viewport'>\n<title>T</title></HEAD><body/></html>"
        val out = withReaderViewport(doc)
        assertFalse(out.contains("1200"))
        assertEquals(1, Regex("name=\"viewport\"|name='viewport'").findAll(out).count())
        assertTrue(out.contains("<HEAD lang=\"en\">$meta"))
    }

    @Test
    fun leavesHeaderTagsAndHeadlessPagesAlone() {
        val doc = "<html><body><header>Top</header><p>x</p></body></html>"
        assertEquals(doc, withReaderViewport(doc))
    }

    @Test
    fun viewportCannotBeZoomedOut() {
        assertTrue(READER_VIEWPORT.contains("width=device-width"))
        assertTrue(READER_VIEWPORT.contains("minimum-scale=1"))
    }
}
