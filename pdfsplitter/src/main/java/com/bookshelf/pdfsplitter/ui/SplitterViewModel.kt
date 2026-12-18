package com.bookshelf.pdfsplitter.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bookshelf.pdfsplitter.core.OutputPart
import com.bookshelf.pdfsplitter.core.PasswordNeededException
import com.bookshelf.pdfsplitter.core.PdfSplitEngine
import com.bookshelf.pdfsplitter.core.PlanResult
import com.bookshelf.pdfsplitter.core.SplitCancelledException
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
)

sealed interface Screen {
    data object Home : Screen
    data class Loading(val message: String) : Screen
    data class Password(val file: File, val displayName: String, val sizeBytes: Long, val wrong: Boolean) : Screen
    data object Ready : Screen
    data class Working(val done: Int, val total: Int) : Screen
    data class Done(val files: List<SavedFile>, val folder: String) : Screen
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
    val message: String? = null,
) {
    val plan: PlanResult
        get() {
            val count = pdf?.pageCount ?: 0
            return when (mode) {
                SplitMode.EVERY_PAGE -> SplitPlan.everyPage(count)
                SplitMode.RANGES -> SplitPlan.ranges(count, rangesText)
                SplitMode.EVERY_N -> SplitPlan.everyN(count, everyNText.trim().toIntOrNull())
                SplitMode.PICK -> SplitPlan.pick(count, picked.sorted(), pickOneFile)
            }
        }
}

class SplitterViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    var thumbnails: Thumbnails? = null
        private set

    private var job: Job? = null
    @Volatile private var cancelRequested = false

    private val context get() = getApplication<Application>()

    fun openPdf(uri: Uri) {
        if (_state.value.screen is Screen.Working) {
            _state.update { it.copy(message = "Wait for the current split to finish, or cancel it first.") }
            return
        }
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
        val count = try {
            withContext(Dispatchers.IO) { PdfSplitEngine.pageCount(file, password, Storage.tempDir(context)) }
        } catch (e: PasswordNeededException) {
            _state.update { it.copy(screen = Screen.Password(file, displayName, size, e.wrongPassword)) }
            return
        }
        thumbnails = withContext(Dispatchers.IO) { Thumbnails.open(file) }
        val pdf = LoadedPdf(file, displayName, SplitPlan.baseName(displayName), count, size, password)
        _state.update {
            UiState(
                screen = Screen.Ready,
                pdf = pdf,
                mode = it.mode,
                everyNText = it.everyNText,
                rangesText = defaultRanges(count),
            )
        }
    }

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
        val parts = (s.plan as? PlanResult.Ok)?.parts ?: return
        cancelRequested = false
        job = viewModelScope.launch {
            _state.update { it.copy(screen = Screen.Working(0, parts.size)) }
            val created = mutableListOf<Pair<android.net.Uri, String>>()
            try {
                val folder = pdf.baseName
                val results = withContext(Dispatchers.IO) {
                    val scope = coroutineContext
                    PdfSplitEngine.open(pdf.file, pdf.password, Storage.tempDir(context)).use { doc ->
                        PdfSplitEngine.split(
                            source = doc,
                            parts = parts,
                            openOutput = { _, part ->
                                val name = SplitPlan.fileName(pdf.baseName, part)
                                val uri = Storage.create(context, folder, name)
                                created += uri to name
                                Storage.open(context, uri)
                            },
                            onProgress = { done, total ->
                                Storage.publish(context, created[done - 1].first)
                                _state.update { it.copy(screen = Screen.Working(done, total)) }
                            },
                            isCancelled = { cancelRequested || !scope.isActive },
                            tempDir = Storage.tempDir(context),
                            titleFor = { part -> "${pdf.baseName} (pages ${part.label.replace("_", ", ")})" },
                        )
                    }
                }
                val saved = results.mapIndexed { i, r ->
                    val (uri, name) = created[i]
                    SavedFile(uri, Storage.nameOf(context, uri, name), r.pageCount, r.bytes)
                }
                _state.update { it.copy(screen = Screen.Done(saved, Storage.shownFolder(folder))) }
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

    fun cancel() {
        cancelRequested = true
    }

    /** Back to the options for the same PDF. */
    fun backToReady() = _state.update { if (it.pdf != null) it.copy(screen = Screen.Ready) else it.copy(screen = Screen.Home) }

    fun reset() {
        job?.cancel()
        viewModelScope.launch { closeThumbnails() }
        _state.update { UiState(mode = it.mode, everyNText = it.everyNText) }
    }

    private suspend fun closeThumbnails() {
        thumbnails?.close()
        thumbnails = null
    }

    override fun onCleared() {
        val t = thumbnails
        thumbnails = null
        if (t != null) runBlocking { t.close() }
    }
}
