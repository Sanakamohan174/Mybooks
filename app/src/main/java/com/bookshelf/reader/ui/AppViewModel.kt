package com.bookshelf.reader.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bookshelf.reader.audio.PlaybackService
import com.bookshelf.reader.data.Book
import com.bookshelf.reader.data.BookRepository
import com.bookshelf.reader.data.Bookmark
import com.bookshelf.reader.data.Shelf
import com.bookshelf.reader.data.SortOrder
import com.bookshelf.reader.data.Track
import com.bookshelf.reader.importer.BookImporter
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Main : Screen
    data class ShelfDetail(val shelfId: Long) : Screen
    data class Reader(val bookId: Long) : Screen
}

enum class ReaderTheme(val label: String, val bg: Long, val fg: Long, val link: Long, val isDark: Boolean) {
    LIGHT("Light", 0xFFFFFFFF, 0xFF202124, 0xFF1A73E8, false),
    SEPIA("Sepia", 0xFFF5ECD7, 0xFF5B4636, 0xFF8B5E3C, false),
    GREY("Grey", 0xFF3C3F44, 0xFFE4E4E4, 0xFF9CC3FF, true),
    DARK("Night", 0xFF000000, 0xFFC8C8C8, 0xFF8AB4F8, true),
}

enum class ReaderFont(val label: String, val css: String?) {
    PUBLISHER("Original", null),
    SERIF("Serif", "Georgia, 'Noto Serif', serif"),
    SANS("Sans", "Roboto, 'Noto Sans', sans-serif"),
    MONO("Mono", "'Roboto Mono', monospace"),
}

/** How pages move: swipe/tap page turns (like Play Books) or one long scroll. */
enum class PageMode(val label: String) { PAGED("Page turn"), SCROLL("Scroll") }

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = BookRepository.get(app)
    private val importer = BookImporter(app, repo)
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val books: StateFlow<List<Book>> = repo.books
    val shelves: StateFlow<List<Shelf>> = repo.shelves
    val loaded: StateFlow<Boolean> = repo.loaded

    val backStack = mutableStateListOf<Screen>(Screen.Main)

    /** 0 = Books, 1 = Audiobooks, 2 = Shelves */
    var mainTab by mutableIntStateOf(0)

    var pendingImports by mutableIntStateOf(0)
        private set

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    // ------------------------------------------------------------ settings

    var sortOrder by mutableStateOf(SortOrder.entries.getOrElse(prefs.getInt("sort", 0)) { SortOrder.RECENT })
        private set
    var textZoom by mutableIntStateOf(prefs.getInt("textZoom", 100))
        private set
    var readerTheme by mutableStateOf(ReaderTheme.entries.getOrElse(prefs.getInt("readerTheme", 0)) { ReaderTheme.LIGHT })
        private set
    var readerFont by mutableStateOf(ReaderFont.entries.getOrElse(prefs.getInt("readerFont", 0)) { ReaderFont.PUBLISHER })
        private set
    var lineSpacing by mutableFloatStateOf(prefs.getFloat("lineSpacing", 1.5f))
        private set
    var margin by mutableIntStateOf(prefs.getInt("margin", 22))
        private set
    var epubPageMode by mutableStateOf(PageMode.entries.getOrElse(prefs.getInt("epubMode", 0)) { PageMode.PAGED })
        private set
    var pdfPageMode by mutableStateOf(PageMode.entries.getOrElse(prefs.getInt("pdfMode", 0)) { PageMode.PAGED })
        private set
    var pdfNight by mutableStateOf(prefs.getBoolean("pdfNight", false))
        private set
    var playbackSpeed by mutableFloatStateOf(prefs.getFloat("speed", 1f))
        private set

    fun updateSortOrder(v: SortOrder) { sortOrder = v; prefs.edit().putInt("sort", v.ordinal).apply() }
    fun updateTextZoom(v: Int) { textZoom = v.coerceIn(50, 300); prefs.edit().putInt("textZoom", textZoom).apply() }
    fun updateReaderTheme(v: ReaderTheme) { readerTheme = v; prefs.edit().putInt("readerTheme", v.ordinal).apply() }
    fun updateReaderFont(v: ReaderFont) { readerFont = v; prefs.edit().putInt("readerFont", v.ordinal).apply() }
    fun updateLineSpacing(v: Float) { lineSpacing = v; prefs.edit().putFloat("lineSpacing", v).apply() }
    fun updateMargin(v: Int) { margin = v; prefs.edit().putInt("margin", v).apply() }
    fun updateEpubPageMode(v: PageMode) { epubPageMode = v; prefs.edit().putInt("epubMode", v.ordinal).apply() }
    fun updatePdfPageMode(v: PageMode) { pdfPageMode = v; prefs.edit().putInt("pdfMode", v.ordinal).apply() }
    fun togglePdfNight() { pdfNight = !pdfNight; prefs.edit().putBoolean("pdfNight", pdfNight).apply() }
    fun updatePlaybackSpeed(v: Float) { playbackSpeed = v; prefs.edit().putFloat("speed", v).apply() }

    init {
        viewModelScope.launch { repo.refresh() }
    }

    // ------------------------------------------------------------ navigation

    fun navigate(screen: Screen) {
        backStack.add(screen)
    }

    fun back() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    fun openBook(book: Book) {
        navigate(Screen.Reader(book.id))
        viewModelScope.launch { repo.markOpened(book.id) }
    }

    fun openBookById(id: Long) {
        books.value.find { it.id == id }?.let { openBook(it) }
    }

    // ------------------------------------------------------------ import

    fun importBooks(uris: List<Uri>, openWhenSingle: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            pendingImports += uris.size
            var imported = 0
            var duplicates = 0
            val failed = mutableListOf<String>()
            var lastId: Long? = null
            for (uri in uris) {
                when (val r = importer.importBook(uri)) {
                    is BookImporter.Result.Imported -> { imported++; lastId = r.id }
                    is BookImporter.Result.Duplicate -> { duplicates++; lastId = r.id }
                    is BookImporter.Result.Failed -> failed.add("${r.name}: ${r.reason}")
                }
                pendingImports--
            }
            report(imported, duplicates, failed, "book")
            val id = lastId
            if (openWhenSingle && uris.size == 1 && id != null) openBookById(id)
        }
    }

    fun importAudiobook(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runAudioImport { importer.importAudiobook(uris) }
    }

    fun importAudioFolder(treeUri: Uri) {
        runAudioImport { importer.importAudioFolder(treeUri) }
    }

    private fun runAudioImport(block: suspend () -> BookImporter.Result) {
        viewModelScope.launch {
            pendingImports++
            when (val r = block()) {
                is BookImporter.Result.Imported -> _messages.tryEmit("Added audiobook “${r.title}”")
                is BookImporter.Result.Duplicate -> _messages.tryEmit("That audiobook is already in your library")
                is BookImporter.Result.Failed -> _messages.tryEmit("Couldn't add ${r.name}: ${r.reason}")
            }
            pendingImports--
        }
    }

    private fun report(imported: Int, duplicates: Int, failed: List<String>, noun: String) {
        val parts = mutableListOf<String>()
        if (imported > 0) parts.add("Added $imported $noun${if (imported == 1) "" else "s"}")
        if (duplicates > 0) parts.add("$duplicates already in library")
        if (failed.isNotEmpty()) parts.add("${failed.size} failed (${failed.first()})")
        if (parts.isNotEmpty()) _messages.tryEmit(parts.joinToString(" · "))
    }

    // ------------------------------------------------------------ books

    fun saveProgress(id: Long, progress: Float, position: String) {
        repo.saveProgressAsync(id, progress, position)
    }

    fun toggleFinished(book: Book) {
        viewModelScope.launch {
            if (book.isFinished) repo.saveProgress(book.id, 0f, "") else repo.saveProgress(book.id, 1f, book.position)
        }
    }

    fun updateDetails(id: Long, title: String, author: String) {
        viewModelScope.launch { repo.updateDetails(id, title.ifBlank { "Untitled" }, author) }
    }

    fun deleteBook(book: Book) {
        viewModelScope.launch {
            PlaybackService.currentPlayer?.let { p ->
                if (p.currentMediaItem?.mediaId?.startsWith("${book.id}:") == true) {
                    p.stop()
                    p.clearMediaItems()
                }
            }
            repo.deleteBook(book)
            _messages.tryEmit("Deleted “${book.title}”")
        }
    }

    suspend fun loadTracks(bookId: Long): List<Track> = repo.getTracks(bookId)

    // ------------------------------------------------------------ bookmarks

    suspend fun loadBookmarks(bookId: Long): List<Bookmark> = repo.getBookmarks(bookId)

    fun addBookmark(bookId: Long, position: String, label: String, progress: Float, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.addBookmark(bookId, position, label, progress)
            _messages.tryEmit("Bookmark added")
            onDone()
        }
    }

    fun deleteBookmark(id: Long, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.deleteBookmark(id)
            onDone()
        }
    }

    // ------------------------------------------------------------ shelves

    fun createShelf(name: String, onCreated: (Long) -> Unit = {}) {
        val n = name.trim()
        if (n.isEmpty()) return
        viewModelScope.launch { onCreated(repo.createShelf(n)) }
    }

    fun renameShelf(id: Long, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        viewModelScope.launch { repo.renameShelf(id, n) }
    }

    fun deleteShelf(id: Long) {
        viewModelScope.launch { repo.deleteShelf(id) }
    }

    fun setBookShelves(bookId: Long, shelfIds: Set<Long>) {
        viewModelScope.launch { repo.setBookShelves(bookId, shelfIds) }
    }

    fun addBooksToShelf(shelfId: Long, bookIds: Collection<Long>) {
        if (bookIds.isEmpty()) return
        viewModelScope.launch {
            repo.addBooksToShelf(shelfId, bookIds)
            _messages.tryEmit("Added ${bookIds.size} to shelf")
        }
    }

    fun removeFromShelf(shelfId: Long, bookId: Long) {
        viewModelScope.launch { repo.removeFromShelf(shelfId, bookId) }
    }
}
