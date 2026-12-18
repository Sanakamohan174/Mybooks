package com.bookshelf.pdfsplitter.core

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.IdentityHashMap

/** Thrown when the PDF needs a password, or the one given is wrong. */
class PasswordNeededException(val wrongPassword: Boolean) : IOException("This PDF is password protected.")

class SplitCancelledException : IOException("Splitting was cancelled.")

/** What was written for one part. */
data class PartResult(val part: OutputPart, val pageCount: Int, val bytes: Long)

/**
 * Splits a PDF with PdfBox. Only Java and PdfBox types here (no Android), so the same code runs
 * in the JVM unit tests on real PDFs.
 *
 * Pages are copied whole: text stays text and images keep their quality. Links between pages are
 * kept when both pages end up in the same file and dropped otherwise, so a part never drags the
 * rest of the book in with it.
 */
object PdfSplitEngine {

    private const val MAIN_MEMORY_BYTES = 48L * 1024 * 1024

    internal fun memory(tempDir: File?): MemoryUsageSetting =
        MemoryUsageSetting.setupMixed(MAIN_MEMORY_BYTES).apply { if (tempDir != null) setTempDir(tempDir) }

    /** Opens [file]. Throws [PasswordNeededException] when a password is needed or wrong. */
    fun open(file: File, password: String? = null, tempDir: File? = null): PDDocument {
        try {
            return PDDocument.load(file, password ?: "", memory(tempDir))
        } catch (e: InvalidPasswordException) {
            throw PasswordNeededException(wrongPassword = !password.isNullOrEmpty())
        }
    }

    /** Page count of [file], or throws (including [PasswordNeededException]). */
    fun pageCount(file: File, password: String? = null, tempDir: File? = null): Int =
        open(file, password, tempDir).use { it.numberOfPages }

    /**
     * Writes every part of [parts] from [source]. [openOutput] gives the stream for part number
     * `index` (0-based); the engine closes it. [onProgress] gets (parts done, total).
     * [isCancelled] is checked between pages.
     */
    fun split(
        source: PDDocument,
        parts: List<OutputPart>,
        openOutput: (index: Int, part: OutputPart) -> OutputStream,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
        tempDir: File? = null,
        titleFor: ((OutputPart) -> String)? = null,
    ): List<PartResult> {
        val count = source.numberOfPages
        parts.forEach { part ->
            part.pages.forEach { require(it in 1..count) { "Page $it is outside 1..$count" } }
        }
        val results = ArrayList<PartResult>(parts.size)
        parts.forEachIndexed { index, part ->
            if (isCancelled()) throw SplitCancelledException()
            buildPart(source, part, isCancelled, tempDir, titleFor?.invoke(part)).use { doc ->
                val counter = CountingStream(openOutput(index, part))
                counter.use { doc.save(it) }
                results += PartResult(part, doc.numberOfPages, counter.count)
            }
            onProgress(index + 1, parts.size)
        }
        return results
    }

    /**
     * Splits [source] in page order into files of at most [maxBytes] each (and at most
     * [maxPages] pages, if set), putting as many pages in each file as fit.
     *
     * Sizes are measured, not guessed: each try is built and saved to [workDir], and the file
     * that fits is what gets written, so every saved file is exactly the size that was checked.
     * A page that is bigger than the limit on its own goes in a file by itself; its result is
     * then over [maxBytes], and the caller can tell the person.
     *
     * [onPartSaved] runs after each file is written; [onProgress] gets (pages done, total pages).
     */
    fun splitBySize(
        source: PDDocument,
        maxBytes: Long,
        maxPages: Int?,
        workDir: File,
        openOutput: (index: Int, part: OutputPart) -> OutputStream,
        onPartSaved: (index: Int, result: PartResult) -> Unit = { _, _ -> },
        onProgress: (pagesDone: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
        tempDir: File? = null,
        titleFor: ((OutputPart) -> String)? = null,
    ): List<PartResult> {
        require(maxBytes > 0) { "maxBytes must be positive" }
        require(maxPages == null || maxPages >= 1) { "maxPages must be at least 1" }
        val total = source.numberOfPages
        workDir.mkdirs()
        val results = ArrayList<PartResult>()
        var start = 1
        var guess = 1
        var tryNumber = 0
        while (start <= total) {
            if (isCancelled()) throw SplitCancelledException()
            val cap = minOf(total - start + 1, maxPages ?: Int.MAX_VALUE)
            var best: Pair<Int, File>? = null // most pages that fit, and that file
            var single: File? = null // page `start` alone, when even that is over the limit

            fun partOf(k: Int) = OutputPart((start until start + k).toList())

            fun fits(k: Int): Boolean {
                val part = partOf(k)
                val file = File(workDir, "try-${tryNumber++}.pdf")
                try {
                    buildPart(source, part, isCancelled, tempDir, titleFor?.invoke(part)).use { doc ->
                        file.outputStream().buffered().use { doc.save(it) }
                    }
                } catch (t: Throwable) {
                    file.delete()
                    throw t
                }
                val ok = file.length() <= maxBytes
                when {
                    ok && k > (best?.first ?: 0) -> { best?.second?.delete(); best = k to file }
                    !ok && k == 1 -> { single?.delete(); single = file }
                    else -> file.delete()
                }
                return ok
            }

            try {
                // lo pages fit (0 = not even one), hi pages don't (cap + 1 = never tried).
                var lo = 0
                var hi = cap + 1
                val first = guess.coerceIn(1, cap)
                if (fits(first)) {
                    lo = first
                    while (lo < cap) {
                        val next = minOf(cap, lo * 2)
                        if (fits(next)) lo = next else { hi = next; break }
                    }
                } else {
                    hi = first
                    while (hi > 1) {
                        val next = hi / 2
                        if (fits(next)) { lo = next; break } else hi = next
                    }
                }
                while (lo > 0 && hi - lo > 1) {
                    val mid = (lo + hi) / 2
                    if (fits(mid)) lo = mid else hi = mid
                }

                val count = if (lo == 0) 1 else lo
                val chosen = if (lo == 0) single!! else best!!.second
                val part = partOf(count)
                val index = results.size
                val bytes = chosen.length()
                openOutput(index, part).use { out -> chosen.inputStream().use { it.copyTo(out) } }
                val result = PartResult(part, count, bytes)
                results += result
                onPartSaved(index, result)
                guess = count
                start += count
                onProgress(start - 1, total)
            } finally {
                best?.second?.delete()
                single?.delete()
            }
        }
        return results
    }

    /** Builds one output document. The caller must save it before [source] is closed. */
    fun buildPart(
        source: PDDocument,
        part: OutputPart,
        isCancelled: () -> Boolean = { false },
        tempDir: File? = null,
        title: String? = null,
    ): PDDocument {
        val dest = PDDocument(memory(tempDir))
        try {
            dest.version = source.version
            source.documentInformation?.let { info ->
                dest.documentInformation = com.tom_roush.pdfbox.pdmodel.PDDocumentInformation(
                    COSDictionary(info.cosObject)
                )
            }
            if (title != null) dest.documentInformation.title = title
            val viewerPrefs = source.documentCatalog.cosObject.getDictionaryObject(COSName.VIEWER_PREFERENCES)
            if (viewerPrefs is COSDictionary) {
                dest.documentCatalog.cosObject.setItem(COSName.VIEWER_PREFERENCES, COSDictionary(viewerPrefs))
            }

            // Source page dictionary -> its copy in this part, for re-pointing links.
            val pageMap = IdentityHashMap<COSDictionary, PDPage>()
            val copies = ArrayList<PDPage>(part.pages.size)
            for (number in part.pages) {
                if (isCancelled()) throw SplitCancelledException()
                val sourcePage = source.getPage(number - 1)
                val copy = copyPage(dest, sourcePage)
                pageMap[sourcePage.cosObject] = copy
                copies += copy
            }
            for (copy in copies) fixAnnotations(copy, pageMap)
            return dest
        } catch (t: Throwable) {
            dest.close()
            throw t
        }
    }

    /** Adds a copy of [sourcePage] (from any document) to the end of [dest]. */
    internal fun copyPage(dest: PDDocument, sourcePage: PDPage): PDPage {
        val copy = dest.importPage(sourcePage)
        // importPage keeps boxes and rotation; inherited resources need copying by hand.
        if (sourcePage.resources != null && !sourcePage.cosObject.containsKey(COSName.RESOURCES)) {
            copy.resources = sourcePage.resources
        }
        copy.cropBox = PDRectangle(sourcePage.cropBox.cosArray)
        copy.mediaBox = PDRectangle(sourcePage.mediaBox.cosArray)
        copy.rotation = sourcePage.rotation
        // Article beads point at other pages; they'd pull the whole book in.
        copy.cosObject.removeItem(COSName.B)
        pruneResources(copy)
        return copy
    }

    private val FORM = COSName.getPDFName("Form")

    /**
     * Some PDFs give every page one shared resource list holding every image and font in the
     * book. Copied as is, each one-page file would carry all of them. Keep only the images and
     * fonts this page's own drawing uses. If the page can't be read with certainty, nothing is
     * removed.
     */
    private fun pruneResources(page: PDPage) {
        val res = page.cosObject.getDictionaryObject(COSName.RESOURCES) as? COSDictionary ?: return
        val xobjects = res.getDictionaryObject(COSName.XOBJECT) as? COSDictionary
        val fonts = res.getDictionaryObject(COSName.FONT) as? COSDictionary
        if ((xobjects?.size() ?: 0) <= 1 && (fonts?.size() ?: 0) <= 1) return
        val usedX = HashSet<COSName>()
        val usedFonts = HashSet<COSName>()
        try {
            val parser = PDFStreamParser(page)
            parser.parse()
            val tokens = parser.tokens
            for (i in tokens.indices) {
                val op = tokens[i] as? Operator ?: continue
                when (op.name) {
                    "Do" -> (tokens.getOrNull(i - 1) as? COSName)?.let { usedX += it }
                    "Tf" -> (tokens.getOrNull(i - 2) as? COSName)?.let { usedFonts += it }
                    // A graphics state can set a font too; keep everything if one does.
                    "gs" -> {
                        val name = tokens.getOrNull(i - 1) as? COSName ?: return
                        val gs = res.getDictionaryObject(COSName.EXT_G_STATE) as? COSDictionary
                        val state = gs?.getDictionaryObject(name) as? COSDictionary
                        if (state != null && state.containsKey(COSName.FONT)) return
                    }
                }
            }
        } catch (e: Exception) {
            return
        }
        for (name in usedX) {
            val x = xobjects?.getDictionaryObject(name) as? COSDictionary ?: continue
            // An old-style form without its own resources borrows the page's: don't prune then.
            if (x.getCOSName(COSName.SUBTYPE) == FORM && !x.containsKey(COSName.RESOURCES)) return
        }
        val newRes = COSDictionary(res)
        var changed = false
        if (xobjects != null && usedX.size < xobjects.size()) {
            newRes.setItem(COSName.XOBJECT, subset(xobjects, usedX)); changed = true
        }
        if (fonts != null && usedFonts.size < fonts.size()) {
            newRes.setItem(COSName.FONT, subset(fonts, usedFonts)); changed = true
        }
        if (changed) page.cosObject.setItem(COSName.RESOURCES, newRes)
    }

    private fun subset(dict: COSDictionary, keep: Set<COSName>): COSDictionary {
        val out = COSDictionary()
        for (name in keep) dict.getItem(name)?.let { out.setItem(name, it) }
        return out
    }

    private val WIDGET = COSName.getPDFName("Widget")
    private val POPUP = COSName.getPDFName("Popup")
    private val IRT = COSName.getPDFName("IRT")
    private val GOTO = COSName.getPDFName("GoTo")
    private val INHERITED_FIELD_KEYS = listOf("FT", "V", "DA", "Ff", "Q", "DR").map { COSName.getPDFName(it) }

    /**
     * Gives the page its own copies of its annotations, with every reference to a page or
     * annotation outside this part removed. Without this, one link or form field can make a
     * one-page file carry the whole original document.
     */
    internal fun fixAnnotations(page: PDPage, pageMap: IdentityHashMap<COSDictionary, PDPage>) {
        val annots = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return
        val originals = ArrayList<COSDictionary>()
        for (i in 0 until annots.size()) {
            (annots.getObject(i) as? COSDictionary)?.let { originals += it }
        }
        val copyOf = IdentityHashMap<COSDictionary, COSDictionary>()
        originals.forEach { copyOf[it] = COSDictionary(it) }

        val fixed = COSArray()
        for (orig in originals) {
            val copy = copyOf.getValue(orig)
            copy.setItem(COSName.P, page)

            // Popups and replies point at another annotation: keep it only if it's on this page.
            for (key in listOf(COSName.PARENT, POPUP, IRT)) {
                val target = deref(copy.getItem(key)) as? COSDictionary ?: continue
                val mapped = copyOf[target]
                when {
                    mapped != null -> copy.setItem(key, mapped)
                    key == COSName.PARENT && WIDGET == orig.getCOSName(COSName.SUBTYPE) -> {
                        // A form field's widget: keep what it inherits so it still looks right.
                        for (k in INHERITED_FIELD_KEYS) {
                            if (!copy.containsKey(k)) inherited(target, k)?.let { copy.setItem(k, it) }
                        }
                        copy.removeItem(key)
                    }
                    else -> copy.removeItem(key)
                }
            }

            // Links to pages: re-point to the copy, or drop the link target if that page isn't here.
            copy.getItem(COSName.DEST)?.let { dest ->
                val newDest = remapDestination(dest, pageMap)
                if (newDest == null) copy.removeItem(COSName.DEST) else copy.setItem(COSName.DEST, newDest)
            }
            (deref(copy.getItem(COSName.A)) as? COSDictionary)?.let { action ->
                if (action.getCOSName(COSName.S) == GOTO) {
                    val newDest = action.getItem(COSName.D)?.let { remapDestination(it, pageMap) }
                    if (newDest == null) {
                        copy.removeItem(COSName.A)
                    } else {
                        val newAction = COSDictionary(action)
                        newAction.setItem(COSName.D, newDest)
                        newAction.removeItem(COSName.NEXT)
                        copy.setItem(COSName.A, newAction)
                    }
                } else if (action.containsKey(COSName.NEXT)) {
                    val newAction = COSDictionary(action)
                    newAction.removeItem(COSName.NEXT)
                    copy.setItem(COSName.A, newAction)
                }
            }
            // Extra actions can also jump to other pages; they're rarely needed in a split file.
            copy.removeItem(COSName.AA)
            fixed.add(copy)
        }
        page.cosObject.setItem(COSName.ANNOTS, fixed)
        // Page-level actions (open/close) can reference other pages too.
        page.cosObject.removeItem(COSName.AA)
    }

    /**
     * A destination is an array whose first item is a page. Named destinations (strings) point
     * into the old document's name tree, which isn't copied, so they're dropped.
     */
    private fun remapDestination(dest: COSBase, pageMap: IdentityHashMap<COSDictionary, PDPage>): COSBase? {
        val array = deref(dest) as? COSArray ?: return null
        if (array.size() == 0) return null
        val target = deref(array.get(0)) as? COSDictionary ?: return null
        val copy = pageMap[target] ?: return null
        val newArray = COSArray()
        newArray.add(copy)
        for (i in 1 until array.size()) newArray.add(array.get(i))
        return newArray
    }

    private fun inherited(field: COSDictionary, key: COSName): COSBase? {
        var node: COSDictionary? = field
        var depth = 0
        while (node != null && depth < 32) {
            node.getDictionaryObject(key)?.let { return it }
            node = node.getDictionaryObject(COSName.PARENT) as? COSDictionary
            depth++
        }
        return null
    }

    private fun deref(base: COSBase?): COSBase? = if (base is COSObject) base.getObject() else base

    private class CountingStream(private val out: OutputStream) : OutputStream() {
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b); count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len); count += len
        }

        override fun flush() = out.flush()
        override fun close() = out.close()
    }
}
