package com.bookshelf.reader.ui.reader

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ViewDay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bookshelf.reader.data.Book
import com.bookshelf.reader.ui.AppViewModel
import com.bookshelf.reader.ui.ImmersiveMode
import com.bookshelf.reader.ui.PageMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Thread-safe wrapper: PdfRenderer can only have one page open at a time. */
private class PdfDoc(file: File) {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = try {
        PdfRenderer(pfd)
    } catch (e: Exception) {
        pfd.close()
        throw e
    }
    private val mutex = Mutex()
    private var closed = false

    val pageCount: Int = renderer.pageCount

    /**
     * Width / height of each page. Only the first page is measured when the book opens, so a big
     * scanned PDF with thousands of pages opens straight away; [measureAll] fills in the rest.
     */
    val pageAspects = mutableStateListOf<Float>().apply {
        val first = if (pageCount > 0) renderer.openPage(0).use { it.width.toFloat() / it.height.coerceAtLeast(1) } else 0.7f
        repeat(pageCount) { add(first) }
    }

    /** Measures every page in the background, one at a time so page renders aren't held up. */
    suspend fun measureAll() {
        for (i in 1 until pageCount) {
            val aspect = mutex.withLock {
                if (closed) return
                runCatching { renderer.openPage(i).use { it.width.toFloat() / it.height.coerceAtLeast(1) } }.getOrNull()
            } ?: continue
            if (aspect > 0f && kotlin.math.abs(aspect - pageAspects[i]) > 0.001f) {
                withContext(Dispatchers.Main) { pageAspects[i] = aspect }
            }
        }
    }

    suspend fun render(index: Int, width: Int): Bitmap? = mutex.withLock {
        if (closed) return@withLock null
        renderer.openPage(index).use { page ->
            var w = width
            var h = (w.toFloat() * page.height / page.width.coerceAtLeast(1)).roundToInt().coerceIn(1, 6000)
            // Keep one page bitmap to a sane size; a zoomed tall scan could otherwise need 60+ MB.
            val pixels = w.toLong() * h
            if (pixels > MAX_PAGE_PIXELS) {
                val f = kotlin.math.sqrt(MAX_PAGE_PIXELS.toDouble() / pixels)
                w = (w * f).toInt().coerceAtLeast(1)
                h = (h * f).toInt().coerceAtLeast(1)
            }
            val bmp = try {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            } catch (e: OutOfMemoryError) {
                // Low on memory: fall back to half resolution rather than a blank page.
                Bitmap.createBitmap((w / 2).coerceAtLeast(1), (h / 2).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            }
            bmp.eraseColor(android.graphics.Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    companion object {
        private const val MAX_PAGE_PIXELS = 8_000_000L // about 32 MB per bitmap
    }

    suspend fun close() = mutex.withLock {
        if (!closed) {
            closed = true
            renderer.close()
            pfd.close()
        }
    }
}

private class BitmapCache : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 4).toInt().coerceAtLeast(16 * 1024 * 1024)) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount

    /** Any already-rendered version of the page, shown while a sharper one renders. */
    fun anyFor(index: Int): Bitmap? = snapshot().entries.firstOrNull { it.key.startsWith("$index:") }?.value
}

private val InvertFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )
    )
)

@Composable
fun PdfReaderScreen(vm: AppViewModel, book: Book) {
    var doc by remember { mutableStateOf<PdfDoc?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(book.id) {
        val opened = try {
            withContext(Dispatchers.IO) { PdfDoc(File(book.filePath)) }
        } catch (e: SecurityException) {
            error = "This PDF is password-protected and can't be opened."
            null
        } catch (e: Exception) {
            error = "Couldn't open this PDF.\n${e.message ?: ""}"
            null
        }
        if (opened != null) {
            doc = opened
            withContext(Dispatchers.IO) { opened.measureAll() }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val d = doc
            if (d != null) CoroutineScope(Dispatchers.IO).launch { d.close() }
        }
    }

    val d = doc
    val err = error
    when {
        err != null -> ReaderError(err) { vm.back() }
        d == null -> ReaderLoading()
        d.pageCount == 0 -> ReaderError("This PDF has no pages.") { vm.back() }
        else -> PdfReaderContent(vm, book, d)
    }
}

@Composable
private fun PdfReaderContent(vm: AppViewModel, book: Book, doc: PdfDoc) {
    val count = doc.pageCount
    var page by remember { mutableIntStateOf(book.position.toIntOrNull()?.coerceIn(0, count - 1) ?: 0) }
    var showBars by remember { mutableStateOf(true) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showGoTo by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var jumpRequest by remember { mutableStateOf<Int?>(null) }
    val cache = remember { BitmapCache() }
    val night = vm.pdfNight
    val mode = vm.pdfPageMode
    val bg = if (night) Color(0xFF111111) else Color(0xFF3A3A3A)

    ImmersiveMode(hidden = !showBars)

    LaunchedEffect(page) {
        delay(400)
        vm.saveProgress(book.id, (page + 1f) / count, page.toString())
    }
    DisposableEffect(Unit) {
        onDispose { vm.saveProgress(book.id, (page + 1f) / count, page.toString()) }
    }

    Box(Modifier.fillMaxSize().background(bg)) {
        key(mode) {
            when (mode) {
                PageMode.PAGED -> PdfPagedView(
                    doc = doc, initialPage = page, night = night, cache = cache,
                    onPageChange = { page = it },
                    jumpRequest = jumpRequest, onJumpHandled = { jumpRequest = null },
                    onToggleBars = { showBars = !showBars },
                )
                PageMode.SCROLL -> PdfScrollView(
                    doc = doc, initialPage = page, night = night, cache = cache,
                    onPageChange = { page = it },
                    jumpRequest = jumpRequest, onJumpHandled = { jumpRequest = null },
                    onToggleBars = { showBars = !showBars },
                )
            }
        }

        ReaderChrome(
            visible = showBars,
            top = {
                ReaderTopBar(
                    title = book.title,
                    subtitle = "Page ${page + 1} of $count",
                    onBack = { vm.back() },
                    container = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    content = MaterialTheme.colorScheme.onSurface,
                ) {
                    IconButton(onClick = {
                        vm.addBookmark(book.id, page.toString(), "Page ${page + 1}", (page + 1f) / count)
                    }) { Icon(Icons.Filled.BookmarkAdd, "Bookmark this page") }
                    IconButton(onClick = { showBookmarks = true }) { Icon(Icons.Filled.Bookmarks, "Bookmarks") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (mode == PageMode.PAGED) "Continuous scroll" else "Page turn (swipe)") },
                                leadingIcon = { Icon(if (mode == PageMode.PAGED) Icons.Filled.ViewDay else Icons.Filled.AutoStories, null) },
                                onClick = {
                                    menu = false
                                    vm.updatePdfPageMode(if (mode == PageMode.PAGED) PageMode.SCROLL else PageMode.PAGED)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (night) "Normal colours" else "Night mode (invert)") },
                                leadingIcon = { Icon(if (night) Icons.Filled.LightMode else Icons.Filled.DarkMode, null) },
                                onClick = { menu = false; vm.togglePdfNight() }
                            )
                            DropdownMenuItem(
                                text = { Text("Go to page…") },
                                onClick = { menu = false; showGoTo = true }
                            )
                        }
                    }
                }
            },
            bottom = {
                PageScrubber(
                    page = page, count = count,
                    hint = if (mode == PageMode.PAGED) "Swipe or tap the edges to turn · pinch or double-tap to zoom"
                    else "Pinch or double-tap to zoom",
                    onSeek = { jumpRequest = it },
                    onLabelClick = { showGoTo = true },
                )
            }
        )
    }

    if (showBookmarks) {
        BookmarksSheet(
            vm = vm, bookId = book.id, currentLabel = "page ${page + 1}",
            onAddCurrent = { done -> vm.addBookmark(book.id, page.toString(), "Page ${page + 1}", (page + 1f) / count, done) },
            onJump = { m -> m.position.toIntOrNull()?.let { jumpRequest = it.coerceIn(0, count - 1) } },
            onDismiss = { showBookmarks = false }
        )
    }
    if (showGoTo) {
        GoToPageDialog(count, onGo = { jumpRequest = it }, onDismiss = { showGoTo = false })
    }
}

// ------------------------------------------------------------------ paged (swipe) mode

@Composable
private fun PdfPagedView(
    doc: PdfDoc,
    initialPage: Int,
    night: Boolean,
    cache: BitmapCache,
    onPageChange: (Int) -> Unit,
    jumpRequest: Int?,
    onJumpHandled: () -> Unit,
    onToggleBars: () -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = initialPage) { doc.pageCount }
    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect {
            zoomed = false
            onPageChange(it)
        }
    }
    LaunchedEffect(jumpRequest) {
        val target = jumpRequest ?: return@LaunchedEffect
        if (abs(target - pagerState.currentPage) <= 3) pagerState.animateScrollToPage(target)
        else pagerState.scrollToPage(target)
        onJumpHandled()
    }

    fun turn(delta: Int) {
        val target = (pagerState.currentPage + delta).coerceIn(0, doc.pageCount - 1)
        if (target != pagerState.currentPage) scope.launch { pagerState.animateScrollToPage(target) }
    }

    HorizontalPager(
        state = pagerState,
        userScrollEnabled = !zoomed,
        beyondViewportPageCount = 1,
        key = { it },
        modifier = Modifier.fillMaxSize(),
    ) { index ->
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // A gentle 3D "page turn": the outgoing page tilts, shrinks and dims as you drag.
                    val offset = ((pagerState.currentPage - index) + pagerState.currentPageOffsetFraction).coerceIn(-1f, 1f)
                    val a = abs(offset)
                    cameraDistance = 14f * density
                    rotationY = offset * 18f
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (offset > 0) 1f else 0f, 0.5f)
                    scaleX = 1f - 0.06f * a
                    scaleY = 1f - 0.06f * a
                    alpha = 1f - 0.35f * a
                }
        ) {
            ZoomablePdfPage(
                doc = doc, index = index, night = night, cache = cache,
                onZoomChange = { if (index == pagerState.currentPage) zoomed = it },
                onTap = { x, width ->
                    when {
                        x < width * 0.28f -> turn(-1)
                        x > width * 0.72f -> turn(1)
                        else -> onToggleBars()
                    }
                }
            )
        }
    }
}

@Composable
private fun ZoomablePdfPage(
    doc: PdfDoc,
    index: Int,
    night: Boolean,
    cache: BitmapCache,
    onZoomChange: (Boolean) -> Unit,
    onTap: (x: Float, width: Int) -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val aspect = doc.pageAspects[index]
        val fitW: Float
        val fitH: Float
        if (boxW / boxH > aspect) {
            fitH = boxH
            fitW = boxH * aspect
        } else {
            fitW = boxW
            fitH = boxW / aspect
        }
        val renderW = (fitW * (if (scale > 1.6f) 2.5f else 1f)).roundToInt().coerceIn(1, 2600)

        fun clamp(o: Offset, s: Float): Offset {
            val maxX = max(0f, (fitW * s - boxW) / 2f)
            val maxY = max(0f, (fitH * s - boxH) / 2f)
            return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
        }

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(index) {
                    detectTapGestures(
                        onTap = { onTap(it.x, size.width) },
                        onDoubleTap = { tap ->
                            if (scale > 1f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                val s = 2.5f
                                val center = Offset(size.width / 2f, size.height / 2f)
                                scale = s
                                offset = clamp((center - tap) * (s - 1f), s)
                            }
                            onZoomChange(scale > 1f)
                        }
                    )
                }
                .pointerInput(index) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val fingers = event.changes.count { it.pressed }
                            if (fingers >= 2 || scale > 1f) {
                                val newScale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                                offset = clamp(offset + event.calculatePan(), newScale)
                                scale = newScale
                                if (scale < 1.02f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                }
                                onZoomChange(scale > 1f)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            PdfPageImage(
                doc, index, renderW, night, cache,
                Modifier
                    .size(with(density) { fitW.toDp() }, with(density) { fitH.toDp() })
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        }
    }
}

// ------------------------------------------------------------------ continuous scroll mode

@Composable
private fun PdfScrollView(
    doc: PdfDoc,
    initialPage: Int,
    night: Boolean,
    cache: BitmapCache,
    onPageChange: (Int) -> Unit,
    jumpRequest: Int?,
    onJumpHandled: () -> Unit,
    onToggleBars: () -> Unit,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialPage)
    var zoom by remember { mutableFloatStateOf(1f) }
    val current by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.firstOrNull { it.offset <= center && it.offset + it.size >= center }?.index
                ?: listState.firstVisibleItemIndex
        }
    }
    LaunchedEffect(Unit) { snapshotFlow { current }.collect { onPageChange(it) } }
    LaunchedEffect(jumpRequest) {
        val target = jumpRequest ?: return@LaunchedEffect
        listState.scrollToItem(target)
        onJumpHandled()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val baseWidth = maxWidth
        val density = LocalDensity.current
        val renderW = with(density) { (baseWidth * (if (zoom > 1.5f) 2f else 1f)).roundToPx() }.coerceIn(1, 2600)
        val hScroll = rememberScrollState()
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    // Two-finger pinch is intercepted before the list sees it; one finger still scrolls.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                zoom = (zoom * event.calculateZoom()).coerceIn(1f, 4f)
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onToggleBars() },
                        onDoubleTap = { zoom = if (zoom > 1.05f) 1f else 2f }
                    )
                }
                .horizontalScroll(hScroll, enabled = zoom > 1.01f)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.width(baseWidth * zoom).fillMaxHeight(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(doc.pageCount) { i ->
                    PdfPageImage(doc, i, renderW, night, cache, Modifier.fillMaxWidth().aspectRatio(doc.pageAspects[i]))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ shared pieces

@Composable
private fun PdfPageImage(doc: PdfDoc, index: Int, renderW: Int, night: Boolean, cache: BitmapCache, modifier: Modifier) {
    val key = "$index:$renderW"
    var bmp by remember(key) { mutableStateOf(cache.get(key) ?: cache.anyFor(index)) }
    LaunchedEffect(key) {
        if (cache.get(key) == null) {
            val b = withContext(Dispatchers.IO) { runCatching { doc.render(index, renderW) }.getOrNull() }
            if (b != null) {
                cache.put(key, b)
                bmp = b
            }
        }
    }
    Box(modifier.background(if (night) Color.Black else Color.White), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            val img = remember(b) { b.asImageBitmap() }
            Image(
                img, contentDescription = "Page ${index + 1}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
                colorFilter = if (night) InvertFilter else null
            )
        } else {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
fun PageScrubber(page: Int, count: Int, hint: String?, onSeek: (Int) -> Unit, onLabelClick: () -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging?.roundToInt() ?: page
    Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f), tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp)) {
            if (count > 1) {
                Slider(
                    value = dragging ?: page.toFloat(),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { onSeek(it.roundToInt()) }
                        dragging = null
                    },
                    valueRange = 0f..(count - 1).toFloat(),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onLabelClick) { Text("Page ${shown + 1} of $count") }
                Spacer(Modifier.weight(1f))
                Text("${((shown + 1f) / count * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
            }
            if (hint != null) {
                Text(
                    hint, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, bottom = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun GoToPageDialog(count: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val n = text.toIntOrNull()
    val valid = n != null && n in 1..count
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to page") },
        text = {
            OutlinedTextField(
                text, { text = it.filter(Char::isDigit).take(6) }, singleLine = true,
                label = { Text("1 – $count") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onGo((n ?: 1) - 1); onDismiss() }) { Text("Go") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
