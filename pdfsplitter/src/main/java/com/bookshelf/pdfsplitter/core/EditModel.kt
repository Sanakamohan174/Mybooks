package com.bookshelf.pdfsplitter.core

/**
 * A point on a page, in the page's own (unrotated) frame: [s] runs 0..1 from the left edge of the
 * crop box to the right, [t] runs 0..1 from the top edge down. Marks are stored this way so they
 * stay on the same spot of the page when the page is turned.
 */
data class Pt(val s: Float, val t: Float)

/** Something drawn on a page by the person. Colours are 0xRRGGBB. */
sealed class Mark {
    /** A pen or highlighter stroke. [widthPt] is in PDF points (1/72 inch). */
    data class Ink(val points: List<Pt>, val color: Int, val widthPt: Float, val highlighter: Boolean) : Mark()

    /** Typed text; [at] is the top-left corner of the first line as the page is shown. */
    data class Note(val at: Pt, val text: String, val sizePt: Float, val color: Int) : Mark()
}

/**
 * One page of the edited PDF: page [page] (1-based) of source file [source] (0 = the PDF that was
 * opened, 1.. = PDFs added later), turned by [addRotation] degrees clockwise, with [marks] on it.
 */
data class EditPage(
    val id: Long,
    val source: Int,
    val page: Int,
    val addRotation: Int = 0,
    val marks: List<Mark> = emptyList(),
)

/** Size of a page's crop box in points, before rotation, and its own rotation. */
data class PageInfo(val widthPt: Float, val heightPt: Float, val rotation: Int) {
    /** Width and height as the page is shown, for a total turn of [turn] degrees. */
    fun shownWidth(turn: Int) = if (Geometry.quarter(turn) % 2 == 1) heightPt else widthPt
    fun shownHeight(turn: Int) = if (Geometry.quarter(turn) % 2 == 1) widthPt else heightPt
}

/**
 * Turning between the page's own frame (s, t) and the frame it is shown in (u, v), both 0..1 with
 * v running down. A turn is clockwise, in multiples of 90 degrees, as PDF's /Rotate is.
 */
object Geometry {
    fun normalize(degrees: Int): Int = (((degrees % 360) + 360) % 360) / 90 * 90

    fun quarter(degrees: Int): Int = normalize(degrees) / 90

    /** Where page point (s, t) appears on a page shown turned by [turn]. */
    fun toShown(p: Pt, turn: Int): Pt = when (quarter(turn)) {
        1 -> Pt(1 - p.t, p.s)
        2 -> Pt(1 - p.s, 1 - p.t)
        3 -> Pt(p.t, 1 - p.s)
        else -> p
    }

    /** The page point under shown point (u, v). */
    fun fromShown(u: Float, v: Float, turn: Int): Pt = when (quarter(turn)) {
        1 -> Pt(v, 1 - u)
        2 -> Pt(1 - u, 1 - v)
        3 -> Pt(1 - v, u)
        else -> Pt(u, v)
    }
}
