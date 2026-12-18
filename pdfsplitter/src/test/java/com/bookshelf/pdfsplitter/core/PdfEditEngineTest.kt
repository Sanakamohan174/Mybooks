package com.bookshelf.pdfsplitter.core

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Edits real PDFs on the JVM. Page n of a test PDF is base + n points wide. */
class PdfEditEngineTest {

    @get:Rule val tmp = TemporaryFolder()

    private val fontFile: File = listOf(
        "src/main/assets/fonts/DejaVuSans.ttf",
        "pdfsplitter/src/main/assets/fonts/DejaVuSans.ttf",
        System.getProperty("pdfsplitter.font") ?: "",
    ).map(::File).first { it.isFile }

    private fun makePdf(pages: Int, base: Int, withLinks: Boolean = false, password: String? = null): File {
        val file = tmp.newFile()
        PDDocument().use { doc ->
            for (n in 1..pages) {
                val page = PDPage(PDRectangle(base + n.toFloat(), 400f))
                page.setContents(PDStream(doc, "0 0 m 10 10 l S".byteInputStream()))
                doc.addPage(page)
            }
            if (withLinks) {
                val link = COSDictionary()
                link.setItem(COSName.TYPE, COSName.ANNOT)
                link.setItem(COSName.SUBTYPE, COSName.getPDFName("Link"))
                link.setItem(COSName.RECT, COSArray().apply { listOf(0, 0, 50, 50).forEach { add(COSInteger.get(it.toLong())) } })
                val dest = COSArray()
                dest.add(doc.getPage(1))
                dest.add(COSName.getPDFName("XYZ"))
                dest.add(COSFloat(0f)); dest.add(COSFloat(0f)); dest.add(COSFloat(0f))
                link.setItem(COSName.DEST, dest)
                doc.getPage(0).cosObject.setItem(COSName.ANNOTS, COSArray().apply { add(link) })
            }
            if (password != null) {
                doc.protect(StandardProtectionPolicy("o-$password", password, AccessPermission()).apply { encryptionKeyLength = 128 })
            }
            doc.save(file)
        }
        return file
    }

    private fun edit(sources: List<File>, pages: List<EditPage>): File {
        val out = tmp.newFile()
        val docs = sources.map { PdfSplitEngine.open(it) }
        try {
            PdfEditEngine.build(docs, pages, font = { fontFile.inputStream() }).use { it.save(out) }
        } finally {
            docs.forEach { it.close() }
        }
        return out
    }

    /** The words drawn on a page, one entry per line, read back through the embedded font. */
    private fun drawnText(doc: PDDocument, index: Int): List<String> {
        val page = doc.getPage(index)
        val res = page.resources ?: return emptyList()
        val fonts = res.fontNames.map { res.getFont(it) }.filterIsInstance<PDType0Font>()
        if (fonts.isEmpty()) return emptyList()
        val font = fonts.single()
        val parser = PDFStreamParser(page)
        parser.parse()
        val tokens: List<Any?> = parser.tokens
        val out = mutableListOf<String>()
        tokens.forEachIndexed { i, tok ->
            if (tok is Operator && tok.name == "Tj") {
                val bytes = (tokens[i - 1] as COSString).bytes
                val sb = StringBuilder()
                var k = 0
                while (k + 1 < bytes.size) {
                    val code = ((bytes[k].toInt() and 0xFF) shl 8) or (bytes[k + 1].toInt() and 0xFF)
                    sb.append(font.toUnicode(code) ?: "")
                    k += 2
                }
                out += sb.toString()
            }
        }
        return out
    }

    private var nextId = 1L
    private fun ep(source: Int, page: Int, turn: Int = 0, marks: List<Mark> = emptyList()) =
        EditPage(nextId++, source, page, turn, marks)

    @Test fun reorderDeleteTurnAndAddFromAnotherPdf() {
        val a = makePdf(6, 100)
        val b = makePdf(3, 200)
        val out = edit(listOf(a, b), listOf(ep(0, 3), ep(1, 2, 90), ep(0, 1, -90), ep(0, 6, 450)))
        PDDocument.load(out).use { d ->
            assertEquals(listOf(103, 202, 101, 106), d.pages.map { it.mediaBox.width.toInt() })
            assertEquals(listOf(0, 90, 270, 90), d.pages.map { it.rotation })
        }
    }

    @Test fun linksFollowTheirPageAndAreCutWhenItIsDeleted() {
        val a = makePdf(3, 100, withLinks = true)
        val kept = edit(listOf(a), listOf(ep(0, 2), ep(0, 1)))
        PDDocument.load(kept).use { d ->
            val link = (d.getPage(1).cosObject.getDictionaryObject(COSName.ANNOTS) as COSArray).getObject(0) as COSDictionary
            val target = (link.getDictionaryObject(COSName.DEST) as COSArray).getObject(0)
            assertTrue(target === d.getPage(0).cosObject)
        }
        val cut = edit(listOf(a), listOf(ep(0, 1), ep(0, 3)))
        PDDocument.load(cut).use { d ->
            assertEquals(2, d.numberOfPages)
            val link = (d.getPage(0).cosObject.getDictionaryObject(COSName.ANNOTS) as COSArray).getObject(0) as COSDictionary
            assertFalse(link.containsKey(COSName.DEST))
        }
    }

    @Test fun marksAreDrawnAndTextCanBeFound() {
        val a = makePdf(2, 300)
        val marks = listOf(
            Mark.Ink(listOf(Pt(0.1f, 0.1f), Pt(0.5f, 0.2f), Pt(0.9f, 0.1f)), 0xD93025, 3f, highlighter = false),
            Mark.Ink(listOf(Pt(0.1f, 0.5f), Pt(0.9f, 0.5f)), 0xFFEB3B, 14f, highlighter = true),
            Mark.Note(Pt(0.1f, 0.7f), "Hello Mohan\nSecond line", 14f, 0x000000),
        )
        val out = edit(listOf(a), listOf(ep(0, 1, marks = marks), ep(0, 2)))
        PDDocument.load(out).use { d ->
            assertEquals(listOf("Hello Mohan", "Second line"), drawnText(d, 0))
            assertEquals(emptyList<String>(), drawnText(d, 1))
        }
    }

    @Test fun lettersTheFontLacksBecomeQuestionMarks() {
        val a = makePdf(1, 300)
        val out = edit(listOf(a), listOf(ep(0, 1, marks = listOf(Mark.Note(Pt(0.1f, 0.1f), "Ok \u0C24 é", 12f, 0)))))
        PDDocument.load(out).use { d ->
            assertEquals(listOf("Ok ? é"), drawnText(d, 0))
        }
    }

    @Test fun lockedPdfCanBeUnlockedForReading() {
        val a = makePdf(3, 100, password = "pw")
        val out = tmp.newFile()
        PdfEditEngine.saveUnlocked(a, "pw", out)
        PDDocument.load(out).use { d ->
            assertFalse(d.isEncrypted)
            assertEquals(3, d.numberOfPages)
        }
    }

    @Test fun geometryRoundTrips() {
        for (turn in listOf(0, 90, 180, 270, -90, 450)) {
            val p = Pt(0.2f, 0.7f)
            val shown = Geometry.toShown(p, turn)
            val back = Geometry.fromShown(shown.s, shown.t, turn)
            assertEquals(p.s, back.s, 1e-5f)
            assertEquals(p.t, back.t, 1e-5f)
        }
        val r90 = Geometry.toShown(Pt(0.2f, 0.7f), 90)
        assertEquals(0.3f, r90.s, 1e-5f)
        assertEquals(0.2f, r90.t, 1e-5f)
        val info = PageInfo(100f, 200f, 0)
        assertEquals(200f, info.shownWidth(90))
        assertEquals(100f, info.shownWidth(180))
    }
}
