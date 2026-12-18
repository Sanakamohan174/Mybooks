package com.bookshelf.pdfsplitter.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bookshelf.pdfsplitter.data.Thumbnails
import kotlinx.coroutines.launch

private const val MAX_ZOOM = 5f

/**
 * Scrolls through every page of the open PDF. Pinch to zoom (up to 5x), double tap to zoom in or
 * back out, and tap the page number to jump to a page.
 */
@Composable
fun ReaderScreen(state: UiState, renderer: Thumbnails?) {
    val pdf = state.pdf ?: return
    val count = pdf.pageCount
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.readerStart.coerceIn(0, (count - 1).coerceAtLeast(0)))
    val hScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var zoom by remember { mutableFloatStateOf(1f) }
    // Scrolling that keeps the pinched spot under the fingers, applied once the zoomed pages are laid out.
    val pending = remember { floatArrayOf(0f, Float.NaN) } // [extra vertical scroll, horizontal target]
    var goTo by remember { mutableStateOf(false) }

    LaunchedEffect(state.readerStart, pdf.file) {
        if (state.readerStart in 0 until count) listState.scrollToItem(state.readerStart)
    }

    fun zoomBy(factor: Float, centroid: Offset) {
        val newZoom = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        val ratio = newZoom / zoom
        if (ratio == 1f) return
        val baseX = if (pending[1].isNaN()) hScroll.value.toFloat() else pending[1]
        pending[1] = ((baseX + centroid.x) * ratio - centroid.x).coerceAtLeast(0f)
        pending[0] += (listState.firstVisibleItemScrollOffset + centroid.y) * (ratio - 1f)
        zoom = newZoom
    }

    LaunchedEffect(zoom) {
        withFrameNanos { }
        val dy = pending[0]
        val x = pending[1]
        pending[0] = 0f
        pending[1] = Float.NaN
        if (dy != 0f) listState.scrollBy(dy)
        if (!x.isNaN()) hScroll.scrollTo(x.toInt().coerceIn(0, hScroll.maxValue))
    }

    val currentPage by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            val item = info.visibleItemsInfo.firstOrNull { it.offset <= middle && it.offset + it.size >= middle }
                ?: info.visibleItemsInfo.firstOrNull()
            (item?.index ?: 0) + 1
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val contentWidth = maxWidth * zoom
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    // Two fingers zoom; one finger is left to the scrolling below.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                val z = event.calculateZoom()
                                if (z != 1f) zoomBy(z, event.calculateCentroid(useCurrent = true))
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { at -> zoomBy(if (zoom > 1.01f) 1f / zoom else 2.5f, at) })
                },
        ) {
            Box(Modifier.fillMaxSize().horizontalScroll(hScroll, enabled = zoom > 1f)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.width(contentWidth).fillMaxHeight(),
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(count, key = { it }) { index ->
                        val info = pdf.infos.getOrNull(index)
                        val ratio = if (info == null) 0.707f
                        else info.shownWidth(info.rotation) / info.shownHeight(info.rotation).coerceAtLeast(1f)
                        PagePicture(
                            renderer = renderer,
                            page = index + 1,
                            addRotation = 0,
                            modifier = Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(0.05f, 20f)),
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp)
                    .clickable { goTo = true },
            ) {
                Text(
                    "$currentPage / $count",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }

    if (goTo) {
        GoToPageDialog(
            count = count,
            current = currentPage,
            onGo = { page ->
                goTo = false
                scope.launch { listState.scrollToItem(page - 1) }
            },
            onDismiss = { goTo = false },
        )
    }
}

@Composable
fun GoToPageDialog(count: Int, current: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit, title: String = "Go to page") {
    var text by remember { mutableStateOf("") }
    val number = text.trim().toIntOrNull()
    val valid = number != null && number in 1..count
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter(Char::isDigit).take(6) },
                label = { Text("Page (1 to $count)") },
                placeholder = { Text("$current") },
                singleLine = true,
                isError = text.isNotEmpty() && !valid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton(onClick = { number?.let(onGo) }, enabled = valid) { Text("Go") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
