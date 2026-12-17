package com.bookshelf.reader.epub

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutDetectionTest {
    @Test
    fun globalPrePaginated() {
        assertTrue(EpubParser.isPrePaginated("pre-paginated", ""))
        assertTrue(EpubParser.isPrePaginated(" Pre-Paginated ", null))
        assertFalse(EpubParser.isPrePaginated("reflowable", ""))
        assertFalse(EpubParser.isPrePaginated(null, ""))
    }

    @Test
    fun itemrefOverridesGlobal() {
        assertTrue(EpubParser.isPrePaginated("reflowable", "page-spread-left rendition:layout-pre-paginated"))
        assertTrue(EpubParser.isPrePaginated(null, "rendition:layout-pre-paginated"))
        assertFalse(EpubParser.isPrePaginated("pre-paginated", "rendition:layout-reflowable"))
    }

    @Test
    fun appleDisplayOptions() {
        val xml = """<display_options><platform name="*"><option name="fixed-layout">true</option></platform></display_options>"""
        assertTrue(EpubParser.appleFixedLayout(xml))
        assertFalse(EpubParser.appleFixedLayout(xml.replace("true", "false")))
        assertFalse(EpubParser.appleFixedLayout(null))
    }
}
