package com.bookshelf.pdfsplitter.core

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.InputStream
import java.util.IdentityHashMap
import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds an edited copy of one or more PDFs: pages in a new order, turned, removed or added from
 * other files, with the person's pen, highlighter and text marks drawn onto them. Like the
 * splitter, pages are copied whole and only Java and PdfBox types are used, so it is tested on the
 * JVM with real files.
 */
object PdfEditEngine {

    /** Highlighter strokes are see-through so the words under them stay readable. */
    const val HIGHLIGHT_ALPHA = 0.4f

    fun pageInfos(doc: PDDocument): List<PageInfo> = doc.pages.map { pageInfo(it) }

    fun pageInfo(page: PDPage): PageInfo {
        val crop = page.cropBox
        return PageInfo(crop.width, crop.height, Geometry.normalize(page.rotation))
    }

    /**
     * Saves a copy of a password-protected PDF without its password, for the page renderer,
     * which can't open locked files.
     */
    fun saveUnlocked(file: File, password: String, out: File, tempDir: File? = null) {
        PdfSplitEngine.open(file, password, tempDir).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            out.outputStream().buffered().use { doc.save(it) }
        }
    }

    /**
     * Builds the edited document. [sources] are open documents (index 0 is the main one);
     * [font] gives the TrueType font used for typed text, read only when some page has text.
     * The caller saves and closes the result, before closing [sources].
     */
    fun build(
        sources: List<PDDocument>,
        pages: List<EditPage>,
        font: () -> InputStream,
        tempDir: File? = null,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): PDDocument {
        require(pages.isNotEmpty()) { "The edited PDF needs at least one page." }
        val dest = PDDocument(PdfSplitEngine.memory(tempDir))
        try {
            val main = sources[0]
            dest.version = main.version
            main.documentInformation?.let { info ->
                dest.documentInformation = PDDocumentInformation(COSDictionary(info.cosObject))
            }
            val viewerPrefs = main.documentCatalog.cosObject.getDictionaryObject(COSName.VIEWER_PREFERENCES)
            if (viewerPrefs is COSDictionary) {
                dest.documentCatalog.cosObject.setItem(COSName.VIEWER_PREFERENCES, COSDictionary(viewerPrefs))
            }

            val pageMap = IdentityHashMap<COSDictionary, PDPage>()
            val copies = ArrayList<PDPage>(pages.size)
            for (ep in pages) {
                if (isCancelled()) throw SplitCancelledException()
                val sourcePage = sources[ep.source].getPage(ep.page - 1)
                val copy = PdfSplitEngine.copyPage(dest, sourcePage)
                copy.rotation = Geometry.normalize(sourcePage.rotation + ep.addRotation)
                pageMap.putIfAbsent(sourcePage.cosObject, copy)
                copies += copy
                onProgress(copies.size, pages.size)
            }
            for (copy in copies) PdfSplitEngine.fixAnnotations(copy, pageMap)

            var loadedFont: PDFont? = null
            val fontFor = { loadedFont ?: font().use { PDType0Font.load(dest, it, true) }.also { loadedFont = it } }
            pages.forEachIndexed { i, ep ->
                if (ep.marks.isNotEmpty()) drawMarks(dest, copies[i], ep.marks, fontFor)
            }
            return dest
        } catch (t: Throwable) {
            dest.close()
            throw t
        }
    }

    private fun drawMarks(doc: PDDocument, page: PDPage, marks: List<Mark>, font: () -> PDFont) {
        val crop = page.cropBox
        val left = crop.lowerLeftX
        val top = crop.upperRightY
        val w = crop.width
        val h = crop.height
        val turn = Geometry.normalize(page.rotation)
        fun x(p: Pt) = left + p.s * w
        fun y(p: Pt) = top - p.t * h

        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            for (mark in marks) {
                when (mark) {
                    is Mark.Ink -> {
                        if (mark.points.isEmpty()) continue
                        cs.saveGraphicsState()
                        if (mark.highlighter) {
                            val gs = PDExtendedGraphicsState()
                            gs.strokingAlphaConstant = HIGHLIGHT_ALPHA
                            gs.blendMode = BlendMode.MULTIPLY
                            cs.setGraphicsStateParameters(gs)
                        }
                        val (r, g, b) = rgb(mark.color)
                        cs.setStrokingColor(r, g, b)
                        cs.setLineWidth(mark.widthPt)
                        cs.setLineCapStyle(1)
                        cs.setLineJoinStyle(1)
                        val first = mark.points.first()
                        cs.moveTo(x(first), y(first))
                        if (mark.points.size == 1) cs.lineTo(x(first) + 0.01f, y(first))
                        for (p in mark.points.drop(1)) cs.lineTo(x(p), y(p))
                        cs.stroke()
                        cs.restoreGraphicsState()
                    }
                    is Mark.Note -> {
                        val f = font()
                        val (r, g, b) = rgb(mark.color)
                        val theta = Math.toRadians(turn.toDouble())
                        cs.saveGraphicsState()
                        cs.setNonStrokingColor(r, g, b)
                        cs.beginText()
                        cs.setFont(f, mark.sizePt)
                        mark.text.split('\n').forEachIndexed { i, line ->
                            // Down the shown page is (sin, -cos) in PDF space for a page turned by theta.
                            val down = mark.sizePt * (0.8f + 1.25f * i)
                            val bx = x(mark.at) + (sin(theta) * down).toFloat()
                            val by = y(mark.at) - (cos(theta) * down).toFloat()
                            cs.setTextMatrix(Matrix.getRotateInstance(theta, bx, by))
                            cs.showText(printable(f, line))
                        }
                        cs.endText()
                        cs.restoreGraphicsState()
                    }
                }
            }
        }
    }

    /** Characters the font can't draw become "?", so one odd character doesn't stop the save. */
    fun printable(font: PDFont, text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val ch = String(Character.toChars(cp))
            i += Character.charCount(cp)
            if (cp < 32) continue
            out.append(if (runCatching { font.encode(ch) }.isSuccess) ch else "?")
        }
        return out.toString()
    }

    private fun rgb(color: Int): Triple<Float, Float, Float> =
        Triple(((color shr 16) and 0xFF) / 255f, ((color shr 8) and 0xFF) / 255f, (color and 0xFF) / 255f)
}
