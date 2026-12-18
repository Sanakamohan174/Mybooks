package com.bookshelf.pdfsplitter.ui

import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bookshelf.pdfsplitter.core.EditPage
import com.bookshelf.pdfsplitter.core.Geometry
import com.bookshelf.pdfsplitter.core.Mark
import com.bookshelf.pdfsplitter.core.Pt
import com.bookshelf.pdfsplitter.data.Storage
import kotlin.math.min

private val PEN_COLORS = listOf(0x000000, 0x1A56DB, 0xD93025, 0x188038)
private val HIGHLIGHT_COLORS = listOf(0xFFEB3B, 0x8BC34A, 0xF48FB1, 0x81D4FA)
private val PEN_WIDTHS = listOf(1.5f, 2.5f, 5f)
private val HIGHLIGHT_WIDTHS = listOf(9f, 14f, 22f)
private val TEXT_SIZES = listOf("Small" to 10f, "Medium" to 14f, "Large" to 20f, "Huge" to 30f)

@Composable
fun EditorScreen(state: UiState, vm: SplitterViewModel, onAddPages: () -> Unit) {
    val e = state.editor
    val typeface = rememberMarkTypeface()
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(selected = e.view == EditView.PAGES, onClick = { vm.setEditView(EditView.PAGES) },
                label = { Text("Pages") })
            FilterChip(selected = e.view == EditView.MARKUP, onClick = { vm.setEditView(EditView.MARKUP) },
                label = { Text("Mark up") }, leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, Modifier.size(18.dp)) })
            Spacer(Modifier.weight(1f))
            IconButton(onClick = vm::undo, enabled = e.undo.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
            }
        }
        Box(Modifier.weight(1f)) {
            when (e.view) {
                EditView.PAGES -> PagesView(state, vm, typeface, onAddPages)
                EditView.MARKUP -> MarkupView(state, vm, typeface)
            }
        }
    }
}

// ---- Pages: turn, remove, reorder, add ----

@Composable
private fun PagesView(state: UiState, vm: SplitterViewModel, typeface: Typeface?, onAddPages: () -> Unit) {
    val e = state.editor
    var moveTo by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (e.selected.isEmpty()) {
                    TextButton(onClick = { vm.selectAllPages(true) }) { Text("Select all") }
                    TextButton(onClick = onAddPages) {
                        Icon(Icons.Filled.PostAdd, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add pages from a PDF")
                    }
                } else {
                    IconButton(onClick = { vm.selectAllPages(false) }) { Icon(Icons.Filled.Close, contentDescription = "Clear selection") }
                    Text("${e.selected.size} picked", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { vm.rotateSelected(-90) }) { Icon(Icons.Filled.RotateLeft, contentDescription = "Turn left") }
                    IconButton(onClick = { vm.rotateSelected(90) }) { Icon(Icons.Filled.RotateRight, contentDescription = "Turn right") }
                    IconButton(onClick = { vm.moveSelected(-1) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Move earlier") }
                    IconButton(onClick = { vm.moveSelected(1) }) { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Move later") }
                    TextButton(onClick = { moveTo = true }) { Text("Move to…") }
                    IconButton(onClick = vm::deleteSelected) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = onAddPages) { Text("Add pages after") }
                }
            }
        }
        Text(
            if (e.selected.isEmpty()) "Tap pages to pick them, then turn, move or remove them."
            else "Arrows move the picked pages one place. Changes are saved as a new PDF.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 100.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(e.pages, key = { _, p -> p.id }) { index, page ->
                EditTile(
                    state = state,
                    vm = vm,
                    index = index,
                    page = page,
                    selected = page.id in e.selected,
                    typeface = typeface,
                )
            }
        }
    }
    if (moveTo) {
        GoToPageDialog(
            count = e.pages.size,
            current = (e.pages.indexOfFirst { it.id in e.selected } + 1).coerceAtLeast(1),
            title = "Move the picked pages to",
            onGo = { vm.moveSelectedTo(it); moveTo = false },
            onDismiss = { moveTo = false },
        )
    }
}

@Composable
private fun EditTile(state: UiState, vm: SplitterViewModel, index: Int, page: EditPage, selected: Boolean, typeface: Typeface?) {
    val info = state.infoOf(page)
    val turn = info.rotation + page.addRotation
    val wPt = info.shownWidth(turn)
    val hPt = info.shownHeight(turn)
    val ratio = (wPt / hPt.coerceAtLeast(1f)).coerceIn(0.05f, 20f)
    val border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.75f).clickable { vm.toggleSelected(page.id) },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 0.75f).border(border, RoundedCornerShape(4.dp)).padding(2.dp)) {
                PagePicture(vm.renderer(page.source), page.page, page.addRotation, Modifier.fillMaxSize())
                if (page.marks.isNotEmpty()) {
                    Canvas(Modifier.fillMaxSize()) { drawMarks(page.marks, turn, size.width / wPt, typeface) }
                }
            }
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "Picked",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp).background(Color.White, CircleShape),
                )
            }
        }
        val from = if (page.source > 0) " · " + (state.sources.getOrNull(page.source)?.name ?: "added") else ""
        Text(
            "${index + 1}$from",
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

// ---- Mark up: pen, highlighter, text, eraser ----

@Composable
private fun MarkupView(state: UiState, vm: SplitterViewModel, typeface: Typeface?) {
    val e = state.editor
    if (e.pages.isEmpty()) return
    val index = e.current.coerceIn(0, e.pages.size - 1)
    var textAt by remember { mutableStateOf<Pt?>(null) }
    var goTo by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PenChip("Pen", Icons.Filled.Edit, e.pen == Pen.PEN) { vm.setPen(Pen.PEN) }
                    PenChip("Highlight", Icons.Filled.BorderColor, e.pen == Pen.HIGHLIGHT) { vm.setPen(Pen.HIGHLIGHT) }
                    PenChip("Text", Icons.Filled.TextFields, e.pen == Pen.TEXT) { vm.setPen(Pen.TEXT) }
                    PenChip("Erase", Icons.Filled.Clear, e.pen == Pen.ERASE) { vm.setPen(Pen.ERASE) }
                }
                if (e.pen != Pen.ERASE) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val colors = if (e.pen == Pen.HIGHLIGHT) HIGHLIGHT_COLORS else PEN_COLORS
                        val chosen = if (e.pen == Pen.HIGHLIGHT) e.highlightColor else e.penColor
                        colors.forEach { c -> ColorDot(c, c == chosen) { vm.setColor(c) } }
                        if (e.pen != Pen.TEXT) {
                            Spacer(Modifier.width(8.dp))
                            val widths = if (e.pen == Pen.HIGHLIGHT) HIGHLIGHT_WIDTHS else PEN_WIDTHS
                            val current = if (e.pen == Pen.HIGHLIGHT) e.highlightWidth else e.penWidth
                            widths.forEachIndexed { i, w -> WidthDot(i, w == current) { vm.setWidth(w) } }
                        }
                    }
                }
                Text(
                    when (e.pen) {
                        Pen.PEN -> "Draw or sign with one finger."
                        Pen.HIGHLIGHT -> "Drag over words to highlight them."
                        Pen.TEXT -> "Tap where the text should start."
                        Pen.ERASE -> "Tap a mark to remove it."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                )
            }
        }
        MarkupPage(state, vm, index, typeface, onTextAt = { textAt = it }, modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.setCurrentPage(index - 1) }, enabled = index > 0) {
                Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous page")
            }
            TextButton(onClick = { goTo = true }) { Text("Page ${index + 1} of ${e.pages.size}") }
            IconButton(onClick = { vm.setCurrentPage(index + 1) }, enabled = index < e.pages.size - 1) {
                Icon(Icons.Filled.ChevronRight, contentDescription = "Next page")
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { vm.rotatePage(index, 90) }) { Icon(Icons.Filled.RotateRight, contentDescription = "Turn page") }
            TextButton(onClick = { vm.clearMarks(index) }, enabled = e.pages[index].marks.isNotEmpty()) { Text("Clear page") }
        }
    }

    textAt?.let { at ->
        TextNoteDialog(
            initialSize = e.textSize,
            onAdd = { text, size ->
                vm.setTextSize(size)
                vm.addMark(index, Mark.Note(at, text, size, e.penColor))
                textAt = null
            },
            onDismiss = { textAt = null },
        )
    }
    if (goTo) {
        GoToPageDialog(
            count = e.pages.size,
            current = index + 1,
            onGo = { vm.setCurrentPage(it - 1); goTo = false },
            onDismiss = { goTo = false },
        )
    }
}

@Composable
private fun PenChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, Modifier.size(18.dp)) },
    )
}

@Composable
private fun ColorDot(color: Int, selected: Boolean, onClick: () -> Unit) {
    val ring = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Box(
        Modifier
            .size(32.dp)
            .border(if (selected) 3.dp else 1.dp, ring, CircleShape)
            .padding(4.dp)
            .background(Color(0xFF000000.toInt() or color), CircleShape)
            .clickable(onClick = onClick),
    )
}

@Composable
private fun WidthDot(step: Int, selected: Boolean, onClick: () -> Unit) {
    val ring = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Box(
        Modifier.size(32.dp).border(if (selected) 3.dp else 1.dp, ring, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size((4 + step * 5).dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
    }
}

/** One page, as big as fits, that takes pen strokes, taps for text and taps to erase. */
@Composable
private fun MarkupPage(
    state: UiState,
    vm: SplitterViewModel,
    index: Int,
    typeface: Typeface?,
    onTextAt: (Pt) -> Unit,
    modifier: Modifier,
) {
    val e = state.editor
    val page = e.pages[index]
    val info = state.infoOf(page)
    val turn = info.rotation + page.addRotation
    val wPt = info.shownWidth(turn).coerceAtLeast(1f)
    val hPt = info.shownHeight(turn).coerceAtLeast(1f)
    val highlighter = e.pen == Pen.HIGHLIGHT
    val color = if (highlighter) e.highlightColor else e.penColor
    val widthPt = if (highlighter) e.highlightWidth else e.penWidth
    val live = remember(page.id) { mutableStateListOf<Offset>() }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val dpPerPt = min(maxWidth.value / wPt, maxHeight.value / hPt)
        Box(Modifier.size((wPt * dpPerPt).dp, (hPt * dpPerPt).dp).shadow(4.dp)) {
            PagePicture(vm.renderer(page.source), page.page, page.addRotation, Modifier.fillMaxSize())
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(e.pen, page, turn, color, widthPt) {
                        fun toPage(o: Offset): Pt = Geometry.fromShown(
                            (o.x / size.width).coerceIn(0f, 1f),
                            (o.y / size.height).coerceIn(0f, 1f),
                            turn,
                        )
                        val pxPerPt = size.width / wPt
                        when (e.pen) {
                            Pen.PEN, Pen.HIGHLIGHT -> awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                live.clear()
                                live.add(down.position)
                                var twoFingers = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } > 1) twoFingers = true
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    if ((change.position - live.last()).getDistance() >= 2f) live.add(change.position)
                                    change.consume()
                                }
                                val points = live.toList()
                                live.clear()
                                if (!twoFingers && points.isNotEmpty()) {
                                    vm.addMark(index, Mark.Ink(points.map(::toPage), color, widthPt, highlighter))
                                }
                            }
                            Pen.TEXT -> detectTapGestures(onTap = { onTextAt(toPage(it)) })
                            Pen.ERASE -> detectTapGestures(onTap = { tap ->
                                val reach = 18.dp.toPx()
                                val hit = page.marks.indices.reversed().firstOrNull { i ->
                                    when (val m = page.marks[i]) {
                                        is Mark.Ink -> {
                                            val r = reach + m.widthPt * pxPerPt / 2
                                            m.points.any { p ->
                                                val s = Geometry.toShown(p, turn)
                                                (Offset(s.s * size.width, s.t * size.height) - tap).getDistance() <= r
                                            }
                                        }
                                        is Mark.Note -> {
                                            val s = Geometry.toShown(m.at, turn)
                                            noteBounds(m, Offset(s.s * size.width, s.t * size.height), pxPerPt).inflate(reach / 2).contains(tap)
                                        }
                                    }
                                }
                                if (hit != null) vm.removeMark(index, hit)
                            })
                        }
                    },
            ) {
                val pxPerPt = size.width / wPt
                drawMarks(page.marks, turn, pxPerPt, typeface)
                if (live.isNotEmpty()) drawInk(live.toList(), color, widthPt * pxPerPt, highlighter)
            }
        }
    }
}

@Composable
private fun TextNoteDialog(initialSize: Float, onAdd: (String, Float) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var size by remember { mutableStateOf(initialSize) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add text") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(2000) },
                    label = { Text("Text") },
                    minLines = 2,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TEXT_SIZES.forEach { (label, pt) ->
                        FilterChip(selected = size == pt, onClick = { size = pt }, label = { Text(label) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(text.trimEnd(), size) }, enabled = text.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The save button under the editor. */
@Composable
fun EditBar(state: UiState, onSave: () -> Unit) {
    val e = state.editor
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            Button(onClick = onSave, enabled = e.pages.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Save, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (e.changed) "Save as new PDF (${e.pages.size} ${if (e.pages.size == 1) "page" else "pages"})" else "Save as new PDF")
            }
            Text(
                "Saves to ${Storage.shownFolder(state.pdf?.baseName ?: "")}. The original stays as it is.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp).align(Alignment.CenterHorizontally),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Asks before leaving the editor with changes that weren't saved. */
@Composable
fun DiscardDialog(onDiscard: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text("Leave without saving?") },
        text = { Text("Your page changes and marks on this PDF will be lost.") },
        confirmButton = { TextButton(onClick = onDiscard) { Text("Leave") } },
        dismissButton = { TextButton(onClick = onKeep) { Text("Keep editing") } },
    )
}
