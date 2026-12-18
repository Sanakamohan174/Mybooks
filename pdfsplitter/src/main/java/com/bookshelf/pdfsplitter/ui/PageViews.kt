package com.bookshelf.pdfsplitter.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import com.bookshelf.pdfsplitter.core.Geometry
import com.bookshelf.pdfsplitter.core.Mark
import com.bookshelf.pdfsplitter.core.PdfEditEngine
import com.bookshelf.pdfsplitter.core.Pt
import com.bookshelf.pdfsplitter.data.Thumbnails

/**
 * A page picture filling its box. [addRotation] turns the page clockwise on top of its own turn;
 * the box should already have the turned page's shape.
 */
@Composable
fun PagePicture(renderer: Thumbnails?, page: Int, addRotation: Int, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.background(Color.White), contentAlignment = Alignment.Center) {
        val quarter = Geometry.quarter(addRotation)
        val boxW = if (constraints.maxWidth == Constraints.Infinity) 600 else constraints.maxWidth
        val boxH = if (constraints.maxHeight == Constraints.Infinity) 800 else constraints.maxHeight
        // The picture is drawn upright for the page's own turn, then turned here.
        val renderW = if (quarter % 2 == 1) boxH else boxW
        val bitmap by produceState<Bitmap?>(
            initialValue = renderer?.cached(page, renderW) ?: renderer?.best(page),
            page, renderW, renderer,
        ) {
            renderer?.render(page, renderW)?.let { value = it }
        }
        val shown = remember(bitmap, quarter) { bitmap?.let { turned(it, quarter * 90) } }
        if (shown != null) {
            Image(shown.asImageBitmap(), contentDescription = "Page $page", contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize())
        } else {
            Text("$page", color = Color.Gray)
        }
    }
}

private fun turned(bitmap: Bitmap, degrees: Int): Bitmap {
    if (degrees % 360 == 0) return bitmap
    val m = android.graphics.Matrix().apply { postRotate(degrees.toFloat()) }
    return runCatching { Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true) }.getOrDefault(bitmap)
}

/** The same font the saved PDF uses for typed text, so text looks the same on screen. */
@Composable
fun rememberMarkTypeface(): Typeface? {
    val context = LocalContext.current
    return remember { runCatching { Typeface.createFromAsset(context.assets, "fonts/DejaVuSans.ttf") }.getOrNull() }
}

/** Where a page point appears in a box of the current size, for a page turned by [turn]. */
fun DrawScope.toPx(p: Pt, turn: Int): Offset {
    val shown = Geometry.toShown(p, turn)
    return Offset(shown.s * size.width, shown.t * size.height)
}

/**
 * Draws [marks] as the saved PDF will show them. [pxPerPt] is the box width over the shown page
 * width in points.
 */
fun DrawScope.drawMarks(marks: List<Mark>, turn: Int, pxPerPt: Float, typeface: Typeface?) {
    for (mark in marks) {
        when (mark) {
            is Mark.Ink -> drawInk(mark.points.map { toPx(it, turn) }, mark.color, mark.widthPt * pxPerPt, mark.highlighter)
            is Mark.Note -> {
                val at = toPx(mark.at, turn)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF000000.toInt() or mark.color
                    textSize = mark.sizePt * pxPerPt
                    if (typeface != null) this.typeface = typeface
                }
                drawIntoCanvas { canvas ->
                    mark.text.split('\n').forEachIndexed { i, line ->
                        val y = at.y + mark.sizePt * (0.8f + 1.25f * i) * pxPerPt
                        canvas.nativeCanvas.drawText(line, at.x, y, paint)
                    }
                }
            }
        }
    }
}

fun DrawScope.drawInk(points: List<Offset>, color: Int, widthPx: Float, highlighter: Boolean) {
    if (points.isEmpty()) return
    val c = Color(0xFF000000.toInt() or color)
    val alpha = if (highlighter) PdfEditEngine.HIGHLIGHT_ALPHA else 1f
    val blend = if (highlighter) BlendMode.Multiply else BlendMode.SrcOver
    if (points.size == 1) {
        drawCircle(c, radius = widthPx / 2, center = points[0], alpha = alpha, blendMode = blend)
        return
    }
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
    }
    drawPath(path, c, alpha = alpha, style = Stroke(width = widthPx, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = blend)
}

/** A rough box around a typed note, in px, for the eraser. */
fun noteBounds(mark: Mark.Note, at: Offset, pxPerPt: Float): androidx.compose.ui.geometry.Rect {
    val lines = mark.text.split('\n')
    val longest = lines.maxOfOrNull { it.length } ?: 0
    val w = longest * mark.sizePt * 0.6f * pxPerPt
    val h = lines.size * mark.sizePt * 1.25f * pxPerPt
    return androidx.compose.ui.geometry.Rect(at.x, at.y, at.x + w, at.y + h)
}

@Composable
fun dpToPx(value: androidx.compose.ui.unit.Dp): Float = with(LocalDensity.current) { value.toPx() }

@Composable
fun BoxedCenter(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
