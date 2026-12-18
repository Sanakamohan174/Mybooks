package com.bookshelf.pdfsplitter.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bookshelf.pdfsplitter.core.EditPage
import com.bookshelf.pdfsplitter.core.Mark
import com.bookshelf.pdfsplitter.core.OutputPart
import com.bookshelf.pdfsplitter.core.PageInfo
import com.bookshelf.pdfsplitter.core.PdfEditEngine
import com.bookshelf.pdfsplitter.core.PasswordNeededException
import com.bookshelf.pdfsplitter.core.PdfSplitEngine
import com.bookshelf.pdfsplitter.core.PlanResult
import com.bookshelf.pdfsplitter.core.SplitCancelledException
import com.bookshelf.pdfsplitter.core.SizeLimitResult
import com.bookshelf.pdfsplitter.core.SplitMode
import com.bookshelf.pdfsplitter.core.SplitPlan
import com.bookshelf.pdfsplitter.data.SavedFile
import com.bookshelf.pdfsplitter.data.Storage
import com.bookshelf.pdfsplitter.data.Thumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class LoadedPdf(
    val file: File,
    val displayName: String,
    val baseName: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val password: String?,
    /** Each page's size and turn, for laying out the reader and editor before pages are drawn. */
    val infos: List<PageInfo> = emptyList(),
)

/** What the person is doing with the open PDF. */
enum class Tool { READ, SPLIT, EDIT }

/** A PDF whose pages are being added in the editor. Index 0 of [UiState.sources] is the open PDF. */
data class SourcePdf(val file: File, val password: String?, val name: String, val infos: List<PageInfo>)

sealed interface Screen {
    data object Home : Screen
    data class Loading(val message: String) : Screen
    data class Password(val file: File, val displayName: String, val sizeBytes: Long, val wrong: Boolean) : Screen
    data object Ready : Screen
    /** [done] of [total] files, or of [total] pages when splitting by size ([byPages]). */
    data class Working(val done: Int, val total: Int, val byPages: Boolean = false, val title: String = "Splitting…") : Screen
    data class Done(val files: List<SavedFile>, val folder: String, val note: String? = null, val edited: Boolean = false) : Screen
}

data class UiState(
    val screen: Screen = Screen.Home,
    val pdf: LoadedPdf? = null,
    val mode: SplitMode = SplitMode.EVERY_PAGE,
    val rangesText: String = "",
    val everyNText: String = "10",
    val picked: Set<Int> = emptySet(),
    val pickedText: String = "",
    val pickOneFile: Boolean = true,
    val maxMbText: String = "10",
    val maxPagesText: String = "",
    val message: String? = null,
    val tool: Tool = Tool.SPLIT,
    val sources: List<SourcePdf> = emptyList(),
    val editor: EditorState = EditorState(),
    /** Page the reader opens at (0-based). */
    val readerStart: Int = 0,
) {
    fun infoOf(page: EditPage): PageInfo =
        sources.getOrNull(page.source)?.infos?.getOrNull(page.page - 1) ?: PageInfo(612f, 792f, 0)

    val sizeLimit: SizeLimitResult
        get() = SplitPlan.sizeLimit(pdf?.pageCount ?: 0, maxMbText, maxPagesText)

    val plan: PlanResult
        get() {
            val count = pdf?.pageCount ?: 0
            return when (mode) {
                SplitMode.EVERY_PAGE -> SplitPlan.everyPage(count)
                SplitMode.RANGES -> SplitPlan.ranges(count, rangesText)
                SplitMode.EVERY_N -> SplitPlan.everyN(count, everyNText.trim().toIntOrNull())
                SplitMode.PICK -> SplitPlan.pick(count, picked.sorted(), pickOneFile)
                // The parts depend on measured sizes, so they're only known while splitting.
                SplitMode.BY_SIZE -> PlanResult.Error("")
            }
        }
}

class SplitterViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Page pictures for each of [UiState.sources]. */
    private val renderers = mutableListOf<Thumbnails?>()
    val thumbnails: Thumbnails? get() = renderers.getOrNull(0)
    fun renderer(source: Int): Thumbnails? = renderers.getOrNull(source)

    private var nextPageId = 1L
    private var pendingTool: Tool? = null

    private var job: Job? = null
    @Volatile private var cancelRequested = false

    private val context get() = getApplication<Application>()

    /** Opens [uri]; [tool] is what to show once it's open (null keeps the current one). */
    fun openPdf(uri: Uri, tool: Tool? = null) {
        if (_state.value.screen is Screen.Working) {
            _state.update { it.copy(message = "Wait for the current split to finish, or cancel it first.") }
            return
        }
        pendingTool = tool
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(screen = Screen.Loading("Opening the PDF…")) }
            closeThumbnails()
            try {
                val info = withContext(Dispatchers.IO) { Storage.info(context, uri) }
                val file = withContext(Dispatchers.IO) { Storage.copyToCache(context, uri, info.size) }
                load(file, info.displayName ?: "document.pdf", file.length(), password = null)
            } catch (e: Exception) {
                fail(e)
            } catch (e: OutOfMemoryError) {
                fail(IOException("This PDF is too big to open on this phone."))
            }
        }
    }

    fun submitPassword(password: String) {
        val screen = _state.value.screen as? Screen.Password ?: return
        job = viewModelScope.launch {
            _state.update { it.copy(screen = Screen.Loading("Unlocking…")) }
            try {
                load(screen.file, screen.displayName, screen.sizeBytes, password)
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    private suspend fun load(file: File, displayName: String, size: Long, password: String?) {
        val opened = try {
            withContext(Dispatchers.IO) { openForViewing(file, password, File(context.cacheDir, "view/main.pdf")) }
        } catch (e: PasswordNeededException) {
            _state.update { it.copy(screen = Screen.Password(file, displayName, size, e.wrongPassword)) }
            return
        }
        withContext(Dispatchers.IO) { File(context.cacheDir, "extra").deleteRecursively() }
        renderers.clear()
        renderers += opened.second
        val infos = opened.first
        val count = infos.size
        val pdf = LoadedPdf(file, displayName, SplitPlan.baseName(displayName), count, size, password, infos)
        val tool = pendingTool ?: _state.value.tool
        pendingTool = null
        _state.update {
            UiState(
                screen = Screen.Ready,
                pdf = pdf,
                mode = it.mode,
                everyNText = it.everyNText,
                maxMbText = it.maxMbText,
                maxPagesText = it.maxPagesText,
                rangesText = defaultRanges(count),
                tool = tool,
                sources = listOf(SourcePdf(file, password, displayName, infos)),
                editor = freshEditor(count, it.editor),
            )
        }
    }

    /**
     * Reads the page sizes of [file] and opens its page pictures. Android's renderer can't open
     * locked PDFs, so those are drawn from an unlocked copy at [unlocked].
     */
    private fun openForViewing(file: File, password: String?, unlocked: File): Pair<List<PageInfo>, Thumbnails?> {
        val tmp = Storage.tempDir(context)
        val (infos, encrypted) = PdfSplitEngine.open(file, password, tmp).use { doc ->
            PdfEditEngine.pageInfos(doc) to doc.isEncrypted
        }
        var pictures = if (encrypted) null else Thumbnails.open(file)
        if (pictures == null) {
            pictures = runCatching {
                unlocked.parentFile?.mkdirs()
                unlocked.delete()
                PdfEditEngine.saveUnlocked(file, password ?: "", unlocked, tmp)
                Thumbnails.open(unlocked)
            }.getOrNull()
        }
        return infos to pictures
    }

    private fun freshEditor(count: Int, old: EditorState): EditorState =
        EditorState(
            pages = (1..count).map { EditPage(nextPageId++, 0, it) },
            pen = old.pen,
            penColor = old.penColor,
            highlightColor = old.highlightColor,
            penWidth = old.penWidth,
            highlightWidth = old.highlightWidth,
            textSize = old.textSize,
        )

    private fun defaultRanges(count: Int): String = when {
        count <= 1 -> "1"
        count < 4 -> "1, 2-$count"
        else -> "1-${count / 2}, ${count / 2 + 1}-$count"
    }

    private fun fail(e: Throwable) {
        val text = when (e) {
            is IOException -> e.message?.takeIf { it.isNotBlank() && !it.contains("Exception") }
                ?: "This PDF couldn't be read. It may be damaged."
            else -> "This PDF couldn't be read. It may be damaged."
        }
        val friendly = if (text.contains("must be a dictionary") || text.contains("trailer") || text.contains("xref") ||
            text.contains("header", ignoreCase = true)) "This PDF couldn't be read. It may be damaged." else text
        _state.update {
            it.copy(screen = if (it.pdf != null) Screen.Ready else Screen.Home, message = friendly)
        }
    }

    fun setMode(mode: SplitMode) = _state.update { it.copy(mode = mode) }
    fun setRanges(text: String) = _state.update { it.copy(rangesText = text) }
    fun setEveryN(text: String) = _state.update { it.copy(everyNText = text.filter(Char::isDigit).take(5)) }
    fun setPickOneFile(one: Boolean) = _state.update { it.copy(pickOneFile = one) }
    fun setMaxMb(text: String) = _state.update { it.copy(maxMbText = text.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(8)) }
    fun setMaxPages(text: String) = _state.update { it.copy(maxPagesText = text.filter(Char::isDigit).take(5)) }

    fun togglePage(page: Int) = _state.update {
        val picked = if (page in it.picked) it.picked - page else it.picked + page
        it.copy(picked = picked, pickedText = SplitPlan.compactLabel(picked.sorted(), Int.MAX_VALUE).replace("_", ", "))
    }

    fun selectAll(all: Boolean) = _state.update {
        val count = it.pdf?.pageCount ?: 0
        val picked = if (all) (1..count).toSet() else emptySet()
        it.copy(picked = picked, pickedText = if (all && count > 0) (if (count == 1) "1" else "1-$count") else "")
    }

    /** Typed pages ("1, 3, 5-8") update the grid as soon as they make sense. */
    fun setPickedText(text: String) = _state.update {
        val count = it.pdf?.pageCount ?: 0
        val (pages, _) = SplitPlan.parsePageList(text, count)
        if (pages != null) it.copy(pickedText = text, picked = pages.toSet())
        else it.copy(pickedText = text)
    }

    fun pickedTextError(s: UiState): String? {
        if (s.pickedText.isBlank()) return null
        return SplitPlan.parsePageList(s.pickedText, s.pdf?.pageCount ?: 0).second
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    fun split() {
        val s = _state.value
        val pdf = s.pdf ?: return
        val limit = if (s.mode == SplitMode.BY_SIZE) {
            (s.sizeLimit as? SizeLimitResult.Ok)?.limit ?: return
        } else null
        val parts = if (limit == null) (s.plan as? PlanResult.Ok)?.parts ?: return else emptyList()
        cancelRequested = false
        job = viewModelScope.launch {
            _state.update {
                it.copy(screen = if (limit == null) Screen.Working(0, parts.size) else Screen.Working(0, pdf.pageCount, byPages = true))
            }
            val created = mutableListOf<Pair<android.net.Uri, String>>()
            val workDir = File(context.cacheDir, "size-tries")
            try {
                val folder = pdf.baseName
                val openOutput = { _: Int, part: OutputPart ->
                    val name = SplitPlan.fileName(pdf.baseName, part)
                    val uri = Storage.create(context, folder, name)
                    created += uri to name
                    Storage.open(context, uri)
                }
                val titleFor = { part: OutputPart -> "${pdf.baseName} (pages ${part.label.replace("_", ", ")})" }
                val results = withContext(Dispatchers.IO) {
                    val scope = coroutineContext
                    val cancelled = { cancelRequested || !scope.isActive }
                    PdfSplitEngine.open(pdf.file, pdf.password, Storage.tempDir(context)).use { doc ->
                        if (limit == null) {
                            PdfSplitEngine.split(
                                source = doc,
                                parts = parts,
                                openOutput = openOutput,
                                onProgress = { done, total ->
                                    Storage.publish(context, created[done - 1].first)
                                    _state.update { it.copy(screen = Screen.Working(done, total)) }
                                },
                                isCancelled = cancelled,
                                tempDir = Storage.tempDir(context),
                                titleFor = titleFor,
                            )
                        } else {
                            workDir.deleteRecursively()
                            try {
                                PdfSplitEngine.splitBySize(
                                    source = doc,
                                    maxBytes = limit.maxBytes,
                                    maxPages = limit.maxPages,
                                    workDir = workDir,
                                    openOutput = openOutput,
                                    onPartSaved = { index, _ -> Storage.publish(context, created[index].first) },
                                    onProgress = { done, total ->
                                        _state.update { it.copy(screen = Screen.Working(done, total, byPages = true)) }
                                    },
                                    isCancelled = cancelled,
                                    tempDir = Storage.tempDir(context),
                                    titleFor = titleFor,
                                )
                            } finally {
                                workDir.deleteRecursively()
                            }
                        }
                    }
                }
                val saved = results.mapIndexed { i, r ->
                    val (uri, name) = created[i]
                    val over = limit != null && r.bytes > limit.maxBytes
                    SavedFile(uri, Storage.nameOf(context, uri, name), r.pageCount, r.bytes, overLimit = over)
                }
                val note = limit?.let { overLimitNote(saved, results.map { it.part }, it) }
                _state.update { it.copy(screen = Screen.Done(saved, Storage.shownFolder(folder), note)) }
            } catch (e: Throwable) {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                    created.forEach { Storage.delete(context, it.first) }
                }
                val text = when (e) {
                    is SplitCancelledException, is kotlinx.coroutines.CancellationException -> "Cancelled. No files were kept."
                    is OutOfMemoryError -> "The phone ran out of memory. Try fewer pages per file."
                    else -> "Splitting failed: ${e.message ?: e.javaClass.simpleName}. No files were kept."
                }
                _state.update { it.copy(screen = Screen.Ready, message = text) }
            }
        }
    }

    /** Explains files that are over the size limit because one page alone is bigger than it. */
    private fun overLimitNote(saved: List<SavedFile>, parts: List<OutputPart>, limit: com.bookshelf.pdfsplitter.core.SizeLimit): String? {
        val over = saved.indices.filter { saved[it].overLimit }
        if (over.isEmpty()) return null
        val max = SplitPlan.mbText(limit.maxBytes)
        if (over.size == 1) {
            val i = over[0]
            val size = android.text.format.Formatter.formatShortFileSize(context, saved[i].bytes)
            return "Page ${parts[i].pages[0]} is $size on its own, so its file is over your $max limit."
        }
        val pages = over.map { parts[it].pages[0] }
        val list = if (pages.size <= 5) pages.dropLast(1).joinToString(", ") + " and " + pages.last()
        else pages.take(5).joinToString(", ") + " and ${pages.size - 5} more"
        return "Pages $list are each over $max on their own, so those ${pages.size} files are over your limit."
    }

    fun cancel() {
        cancelRequested = true
    }

    /** Back to the open PDF, in the tool that was in use. */
    fun backToReady() = _state.update { if (it.pdf != null) it.copy(screen = Screen.Ready) else it.copy(screen = Screen.Home) }

    fun reset() {
        job?.cancel()
        viewModelScope.launch { closeThumbnails() }
        _state.update {
            UiState(mode = it.mode, everyNText = it.everyNText, maxMbText = it.maxMbText, maxPagesText = it.maxPagesText,
                tool = it.tool, editor = freshEditor(0, it.editor))
        }
    }

    private suspend fun closeThumbnails() {
        val all = renderers.toList()
        renderers.clear()
        all.forEach { it?.close() }
    }

    override fun onCleared() {
        val all = renderers.toList()
        renderers.clear()
        runBlocking { all.forEach { it?.close() } }
    }

    // ---- Reader and tools ----

    fun setTool(tool: Tool) = _state.update { it.copy(tool = tool) }

    fun openInReader(page: Int) = _state.update { it.copy(tool = Tool.READ, readerStart = page) }

    // ---- Editor ----

    private fun updateEditor(f: (EditorState) -> EditorState) = _state.update { it.copy(editor = f(it.editor)) }

    /** Changes the page list, keeping the old one for Undo. */
    private fun changePages(f: (List<EditPage>) -> List<EditPage>?) = updateEditor { e ->
        val next = f(e.pages) ?: return@updateEditor e
        if (next == e.pages) e
        else e.copy(pages = next, undo = (e.undo + listOf(e.pages)).takeLast(40), changed = true,
            current = e.current.coerceIn(0, (next.size - 1).coerceAtLeast(0)))
    }

    fun undo() = updateEditor { e ->
        val prev = e.undo.lastOrNull() ?: return@updateEditor e
        val ids = prev.map { it.id }.toSet()
        e.copy(pages = prev, undo = e.undo.dropLast(1), selected = e.selected.filter { it in ids }.toSet(),
            current = e.current.coerceIn(0, (prev.size - 1).coerceAtLeast(0)), changed = true)
    }

    fun toggleSelected(id: Long) = updateEditor { e ->
        e.copy(selected = if (id in e.selected) e.selected - id else e.selected + id)
    }

    fun selectAllPages(all: Boolean) = updateEditor { e ->
        e.copy(selected = if (all) e.pages.map { it.id }.toSet() else emptySet())
    }

    fun rotateSelected(degrees: Int) = changePages { pages ->
        val sel = _state.value.editor.selected
        pages.map { if (it.id in sel) it.copy(addRotation = ((it.addRotation + degrees) % 360 + 360) % 360) else it }
    }

    fun rotatePage(index: Int, degrees: Int) = changePages { pages ->
        pages.mapIndexed { i, p -> if (i == index) p.copy(addRotation = ((p.addRotation + degrees) % 360 + 360) % 360) else p }
    }

    fun deleteSelected() {
        val e = _state.value.editor
        if (e.selected.isEmpty()) return
        if (e.selected.size >= e.pages.size) {
            _state.update { it.copy(message = "A PDF needs at least one page, so the last page can't be removed.") }
            return
        }
        changePages { pages -> pages.filter { it.id !in e.selected } }
        updateEditor { it.copy(selected = emptySet()) }
    }

    /** Moves the selected pages one place earlier ([step] -1) or later (+1), keeping their order. */
    fun moveSelected(step: Int) = changePages { pages ->
        val sel = _state.value.editor.selected
        if (sel.isEmpty()) return@changePages null
        val list = pages.toMutableList()
        val indices = list.indices.filter { list[it].id in sel }
        if (step < 0) {
            if (indices.first() == 0) return@changePages null
            for (i in indices) { val t = list[i - 1]; list[i - 1] = list[i]; list[i] = t }
        } else {
            if (indices.last() == list.size - 1) return@changePages null
            for (i in indices.reversed()) { val t = list[i + 1]; list[i + 1] = list[i]; list[i] = t }
        }
        list
    }

    /** Moves the selected pages so the first of them becomes page [position] (1-based). */
    fun moveSelectedTo(position: Int) = changePages { pages ->
        val sel = _state.value.editor.selected
        if (sel.isEmpty()) return@changePages null
        val moving = pages.filter { it.id in sel }
        val rest = pages.filter { it.id !in sel }
        val at = (position - 1).coerceIn(0, rest.size)
        rest.take(at) + moving + rest.drop(at)
    }

    fun setEditView(view: EditView) = updateEditor { e ->
        // Mark-up opens on the first selected page, if any.
        val first = e.pages.indexOfFirst { it.id in e.selected }
        e.copy(view = view, current = if (view == EditView.MARKUP && first >= 0) first else e.current)
    }

    fun setCurrentPage(index: Int) = updateEditor { e -> e.copy(current = index.coerceIn(0, (e.pages.size - 1).coerceAtLeast(0))) }
    fun setPen(pen: Pen) = updateEditor { it.copy(pen = pen) }
    fun setColor(color: Int) = updateEditor { if (it.pen == Pen.HIGHLIGHT) it.copy(highlightColor = color) else it.copy(penColor = color) }
    fun setWidth(width: Float) = updateEditor { if (it.pen == Pen.HIGHLIGHT) it.copy(highlightWidth = width) else it.copy(penWidth = width) }
    fun setTextSize(size: Float) = updateEditor { it.copy(textSize = size) }

    fun addMark(index: Int, mark: Mark) = changePages { pages ->
        pages.mapIndexed { i, p -> if (i == index) p.copy(marks = p.marks + mark) else p }
    }

    fun removeMark(index: Int, markIndex: Int) = changePages { pages ->
        pages.mapIndexed { i, p -> if (i == index) p.copy(marks = p.marks.filterIndexed { m, _ -> m != markIndex }) else p }
    }

    fun clearMarks(index: Int) = changePages { pages ->
        pages.mapIndexed { i, p -> if (i == index) p.copy(marks = emptyList()) else p }
    }

    /** Adds all pages of another PDF after the last selected page, or at the end. */
    fun addPagesFrom(uri: Uri) {
        if (_state.value.pdf == null) return
        job = viewModelScope.launch {
            try {
                val index = _state.value.sources.size
                val dir = File(context.cacheDir, "extra").apply { mkdirs() }
                val info = withContext(Dispatchers.IO) { Storage.info(context, uri) }
                val file = File(dir, "extra-$index.pdf")
                withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Couldn't open that file.")
                    input.use { i -> file.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
                }
                val opened = try {
                    withContext(Dispatchers.IO) { openForViewing(file, null, File(context.cacheDir, "view/extra-$index.pdf")) }
                } catch (e: PasswordNeededException) {
                    file.delete()
                    _state.update { it.copy(message = "That PDF has a password. Remove the password first, then add its pages.") }
                    return@launch
                }
                renderers += opened.second
                val name = info.displayName ?: "PDF ${index + 1}"
                val source = SourcePdf(file, null, name, opened.first)
                val added = (1..opened.first.size).map { EditPage(nextPageId++, index, it) }
                _state.update { s ->
                    val e = s.editor
                    val lastSel = e.pages.indexOfLast { it.id in e.selected }
                    val at = if (lastSel >= 0) lastSel + 1 else e.pages.size
                    val pages = e.pages.take(at) + added + e.pages.drop(at)
                    s.copy(
                        sources = s.sources + source,
                        editor = e.copy(pages = pages, undo = (e.undo + listOf(e.pages)).takeLast(40),
                            selected = added.map { it.id }.toSet(), changed = true),
                        message = "Added ${added.size} ${if (added.size == 1) "page" else "pages"} from $name.",
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(message = "Couldn't add pages from that file. It may be damaged.") }
            }
        }
    }

    /** Saves the edited PDF as a new file next to the splits. The original isn't changed. */
    fun saveEdits() {
        val s = _state.value
        val pdf = s.pdf ?: return
        val pages = s.editor.pages
        if (pages.isEmpty()) return
        cancelRequested = false
        job = viewModelScope.launch {
            _state.update { it.copy(screen = Screen.Working(0, pages.size, byPages = true, title = "Saving your edited PDF…")) }
            var created: Uri? = null
            try {
                val folder = pdf.baseName
                val name = "${pdf.baseName}_edited.pdf"
                val bytes = withContext(Dispatchers.IO) {
                    val scope = coroutineContext
                    val cancelled = { cancelRequested || !scope.isActive }
                    val tmp = Storage.tempDir(context)
                    val docs = s.sources.map { PdfSplitEngine.open(it.file, it.password, tmp) }
                    try {
                        PdfEditEngine.build(
                            sources = docs,
                            pages = pages,
                            font = { context.assets.open("fonts/DejaVuSans.ttf") },
                            tempDir = tmp,
                            isCancelled = cancelled,
                            onProgress = { done, total ->
                                _state.update { it.copy(screen = Screen.Working(done, total, byPages = true, title = "Saving your edited PDF…")) }
                            },
                        ).use { out ->
                            if (cancelled()) throw SplitCancelledException()
                            val uri = Storage.create(context, folder, name)
                            created = uri
                            val counter = CountingStream(Storage.open(context, uri))
                            counter.use { out.save(it) }
                            Storage.publish(context, uri)
                            counter.count
                        }
                    } finally {
                        docs.forEach { runCatching { it.close() } }
                    }
                }
                val uri = created!!
                val saved = SavedFile(uri, Storage.nameOf(context, uri, name), pages.size, bytes)
                _state.update {
                    it.copy(
                        screen = Screen.Done(listOf(saved), Storage.shownFolder(folder),
                            note = "Your original PDF wasn't changed.", edited = true),
                        editor = it.editor.copy(changed = false),
                    )
                }
            } catch (e: Throwable) {
                created?.let { uri -> withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { Storage.delete(context, uri) } }
                val text = when (e) {
                    is SplitCancelledException, is kotlinx.coroutines.CancellationException -> "Cancelled. Nothing was saved."
                    is OutOfMemoryError -> "The phone ran out of memory while saving."
                    else -> "Saving failed: ${e.message ?: e.javaClass.simpleName}. Nothing was saved."
                }
                _state.update { it.copy(screen = Screen.Ready, message = text) }
            }
        }
    }
}

enum class EditView { PAGES, MARKUP }
enum class Pen { PEN, HIGHLIGHT, TEXT, ERASE }

data class EditorState(
    val pages: List<EditPage> = emptyList(),
    val selected: Set<Long> = emptySet(),
    val view: EditView = EditView.PAGES,
    /** Page shown in mark-up, as an index into [pages]. */
    val current: Int = 0,
    val pen: Pen = Pen.PEN,
    val penColor: Int = 0x000000,
    val highlightColor: Int = 0xFFEB3B,
    val penWidth: Float = 2.5f,
    val highlightWidth: Float = 14f,
    val textSize: Float = 14f,
    val undo: List<List<EditPage>> = emptyList(),
    /** True once something was changed since the PDF was opened or last saved. */
    val changed: Boolean = false,
)

/** Counts the bytes written, to show the saved file's size. */
private class CountingStream(private val out: java.io.OutputStream) : java.io.OutputStream() {
    var count = 0L
        private set
    override fun write(b: Int) { out.write(b); count++ }
    override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); count += len }
    override fun flush() = out.flush()
    override fun close() = out.close()
}
