package com.bookshelf.pdfsplitter.core

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import kotlin.random.Random

/**
 * Splits real PDF files with PdfBox on the JVM. Page n of each test PDF is 100 + n points wide,
 * so a page's width says which source page it came from.
 */
class PdfSplitEngineTest {

    @get:Rule val tmp = TemporaryFolder()

    private val imageBytes = 200_000

    /** Pages share one inherited resource list holding every page's image (the bloat case). */
    private fun makePdf(pages: Int, withLinks: Boolean = false, encrypt: String? = null): File {
        val file = tmp.newFile("src-${Random.nextInt()}.pdf")
        PDDocument().use { doc ->
            val sharedXObjects = COSDictionary()
            val random = Random(1)
            for (n in 1..pages) {
                val image = PDStream(doc, random.nextBytes(imageBytes).inputStream()).cosObject
                image.setItem(COSName.TYPE, COSName.XOBJECT)
                image.setItem(COSName.SUBTYPE, COSName.IMAGE)
                image.setInt(COSName.WIDTH, 1)
                image.setInt(COSName.HEIGHT, 1)
                image.setInt(COSName.BITS_PER_COMPONENT, 8)
                image.setItem(COSName.COLORSPACE, COSName.DEVICEGRAY)
                sharedXObjects.setItem(COSName.getPDFName("Im$n"), image)
            }
            val sharedRes = COSDictionary()
            sharedRes.setItem(COSName.XOBJECT, sharedXObjects)
            doc.pages.cosObject.setItem(COSName.RESOURCES, sharedRes) // inherited by every page

            for (n in 1..pages) {
                val page = PDPage(PDRectangle(100f + n, 300f))
                page.cosObject.removeItem(COSName.RESOURCES)
                val content = "q 10 0 0 10 0 0 cm /Im$n Do Q".toByteArray()
                page.setContents(PDStream(doc, content.inputStream()))
                doc.addPage(page)
            }
            if (withLinks) {
                // Page 1 links to page 2, page 2 links to page 1.
                for ((from, to) in listOf(1 to 2, 2 to 1)) {
                    val link = COSDictionary()
                    link.setItem(COSName.TYPE, COSName.ANNOT)
                    link.setItem(COSName.SUBTYPE, COSName.getPDFName("Link"))
                    link.setItem(COSName.RECT, COSArray().apply { listOf(0, 0, 50, 50).forEach { add(COSInteger.get(it.toLong())) } })
                    link.setItem(COSName.P, doc.getPage(from - 1))
                    val dest = COSArray()
                    dest.add(doc.getPage(to - 1))
                    dest.add(COSName.getPDFName("XYZ"))
                    dest.add(COSFloat(0f)); dest.add(COSFloat(0f)); dest.add(COSFloat(0f))
                    link.setItem(COSName.DEST, dest)
                    doc.getPage(from - 1).cosObject.setItem(COSName.ANNOTS, COSArray().apply { add(link) })
                }
            }
            if (encrypt != null) {
                val policy = StandardProtectionPolicy("owner-$encrypt", encrypt, AccessPermission())
                policy.encryptionKeyLength = 128
                doc.protect(policy)
            }
            doc.save(file)
        }
        return file
    }

    private fun widths(file: File): List<Int> = PDDocument.load(file).use { d -> d.pages.map { it.mediaBox.width.toInt() - 100 } }

    private fun runSplit(src: File, parts: List<OutputPart>, password: String? = null): List<File> {
        val outs = parts.indices.map { tmp.root.resolve("out-${src.nameWithoutExtension}-$it.pdf") }
        PdfSplitEngine.open(src, password).use { doc ->
            val results = PdfSplitEngine.split(doc, parts, { i, _ -> FileOutputStream(outs[i]) })
            results.forEachIndexed { i, r ->
                assertEquals(parts[i].pages.size, r.pageCount)
                assertEquals(outs[i].length(), r.bytes)
            }
        }
        return outs
    }

    @Test fun everyPageGivesOnePagePerFileAndOnlyItsImage() {
        val src = makePdf(12)
        val outs = runSplit(src, (SplitPlan.everyPage(12) as PlanResult.Ok).parts)
        assertEquals(12, outs.size)
        outs.forEachIndexed { i, f -> assertEquals(listOf(i + 1), widths(f)) }
        // Each file holds its own image only, not all twelve.
        outs.forEach { assertTrue("${it.name} is ${it.length()} bytes", it.length() < imageBytes * 2) }
        PDDocument.load(outs[4]).use { d ->
            val names = PDResources(d.getPage(0).cosObject.getDictionaryObject(COSName.RESOURCES) as COSDictionary).xObjectNames.map { it.name }
            assertEquals(listOf("Im5"), names)
        }
    }

    @Test fun rangesEveryNAndPick() {
        val src = makePdf(12)
        val r = runSplit(src, (SplitPlan.ranges(12, "1-5, 6-10, 11-") as PlanResult.Ok).parts)
        assertEquals(listOf((1..5).toList(), (6..10).toList(), listOf(11, 12)), r.map(::widths))

        val n = runSplit(src, (SplitPlan.everyN(12, 5) as PlanResult.Ok).parts)
        assertEquals(listOf(5, 5, 2), n.map { widths(it).size })

        val p = runSplit(src, (SplitPlan.pick(12, listOf(9, 2, 4), oneFile = true) as PlanResult.Ok).parts)
        assertEquals(listOf(listOf(9, 2, 4)), p.map(::widths))
    }

    @Test fun linksKeptInsideAPartAndCutOutsideIt() {
        val src = makePdf(4, withLinks = true)
        val together = runSplit(src, listOf(OutputPart(listOf(1, 2)))).single()
        PDDocument.load(together).use { d ->
            val link = (d.getPage(0).cosObject.getDictionaryObject(COSName.ANNOTS) as COSArray).getObject(0) as COSDictionary
            val target = (link.getDictionaryObject(COSName.DEST) as COSArray).getObject(0)
            assertTrue(target === d.getPage(1).cosObject)
        }
        val alone = runSplit(src, listOf(OutputPart(listOf(1)))).single()
        PDDocument.load(alone).use { d ->
            assertEquals(1, d.numberOfPages)
            val link = (d.getPage(0).cosObject.getDictionaryObject(COSName.ANNOTS) as COSArray).getObject(0) as COSDictionary
            assertNull(link.getDictionaryObject(COSName.DEST))
        }
        assertTrue(alone.length() < imageBytes * 2)
    }

    @Test fun passwordProtectedPdf() {
        val src = makePdf(3, encrypt = "secret")
        try {
            PdfSplitEngine.pageCount(src); fail("should ask for a password")
        } catch (e: PasswordNeededException) {
            assertFalse(e.wrongPassword)
        }
        try {
            PdfSplitEngine.pageCount(src, "nope"); fail("wrong password accepted")
        } catch (e: PasswordNeededException) {
            assertTrue(e.wrongPassword)
        }
        assertEquals(3, PdfSplitEngine.pageCount(src, "secret"))
        val outs = runSplit(src, (SplitPlan.everyPage(3) as PlanResult.Ok).parts, password = "secret")
        // Output files open without the password.
        outs.forEachIndexed { i, f -> PDDocument.load(f).use { d -> assertFalse(d.isEncrypted); assertEquals(1, d.numberOfPages) }; assertEquals(listOf(i + 1), widths(f)) }
    }

    @Test fun cancelStopsTheSplit() {
        val src = makePdf(5)
        var calls = 0
        PdfSplitEngine.open(src).use { doc ->
            try {
                PdfSplitEngine.split(doc, (SplitPlan.everyPage(5) as PlanResult.Ok).parts,
                    { _, _ -> java.io.ByteArrayOutputStream() }, isCancelled = { calls++ > 3 })
                fail("should have been cancelled")
            } catch (e: SplitCancelledException) {
                assertNotNull(e.message)
            }
        }
    }

    private fun runBySize(src: File, maxBytes: Long, maxPages: Int? = null): List<Pair<File, PartResult>> {
        val work = tmp.newFolder()
        val outs = ArrayList<File>()
        val saved = ArrayList<Int>()
        var lastProgress = 0
        val results = PdfSplitEngine.open(src).use { doc ->
            PdfSplitEngine.splitBySize(
                doc, maxBytes, maxPages, work,
                openOutput = { i, _ -> tmp.root.resolve("size-${src.nameWithoutExtension}-$maxBytes-$maxPages-$i.pdf").also { outs += it }.outputStream() },
                onPartSaved = { i, _ -> saved += i },
                onProgress = { done, _ -> assertTrue(done > lastProgress); lastProgress = done },
            )
        }
        assertEquals(results.indices.toList(), saved)
        assertEquals(0, work.listFiles()!!.size) // tries are cleaned up
        results.forEachIndexed { i, r ->
            assertEquals(outs[i].length(), r.bytes)
            assertEquals(r.part.pages, widths(outs[i]))
        }
        // Pages stay in order and every page is in exactly one file.
        val total = PDDocument.load(src).use { it.numberOfPages }
        assertEquals(total, lastProgress)
        assertEquals((1..total).toList(), results.flatMap { it.part.pages })
        return outs.zip(results)
    }

    @Test fun bySizeFillsEachFileUpToTheLimit() {
        val src = makePdf(12)
        // About 200 KB a page: three fit under 700 KB, four don't.
        val parts = runBySize(src, 700_000)
        assertEquals(listOf(3, 3, 3, 3), parts.map { it.second.pageCount })
        parts.forEach { (f, _) -> assertTrue("${f.name} is ${f.length()} bytes", f.length() <= 700_000) }
    }

    @Test fun bySizeWithAPageLimitKeepsUnderBoth() {
        val src = makePdf(11)
        assertEquals(listOf(2, 2, 2, 2, 2, 1), runBySize(src, 700_000, maxPages = 2).map { it.second.pageCount })
        assertEquals(listOf(3, 3, 3, 2), runBySize(src, 700_000, maxPages = 5).map { it.second.pageCount })
    }

    @Test fun bySizeGivesAnOversizedPageItsOwnFile() {
        val src = makePdf(5)
        val parts = runBySize(src, 150_000)
        assertEquals(5, parts.size)
        parts.forEach { (_, r) -> assertEquals(1, r.pageCount); assertTrue(r.bytes > 150_000) }
    }

    @Test fun bySizeKeepsASmallPdfInOneFile() {
        val src = makePdf(6)
        assertEquals(listOf(6), runBySize(src, 50 * SplitPlan.MB).map { it.second.pageCount })
    }

    @Test fun bySizeCanBeCancelled() {
        val src = makePdf(8)
        var calls = 0
        try {
            PdfSplitEngine.open(src).use { doc ->
                PdfSplitEngine.splitBySize(doc, 700_000, null, tmp.newFolder(),
                    openOutput = { _, _ -> java.io.ByteArrayOutputStream() },
                    isCancelled = { ++calls > 5 })
            }
            fail("expected cancel")
        } catch (e: SplitCancelledException) {
            // expected
        }
    }
}
