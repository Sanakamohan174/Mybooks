package com.bookshelf.reader.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private class BookDatabase(context: Context) :
    SQLiteOpenHelper(context, "bookshelf.db", null, 1) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE books(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                author TEXT NOT NULL DEFAULT '',
                format TEXT NOT NULL,
                file_path TEXT NOT NULL,
                cover_path TEXT,
                added_at INTEGER NOT NULL,
                last_opened_at INTEGER NOT NULL DEFAULT 0,
                progress REAL NOT NULL DEFAULT 0,
                position TEXT NOT NULL DEFAULT '',
                size_bytes INTEGER NOT NULL DEFAULT 0,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                content_hash TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_books_hash ON books(content_hash)")
        db.execSQL(
            """
            CREATE TABLE shelves(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE shelf_books(
                shelf_id INTEGER NOT NULL REFERENCES shelves(id) ON DELETE CASCADE,
                book_id INTEGER NOT NULL REFERENCES books(id) ON DELETE CASCADE,
                added_at INTEGER NOT NULL,
                PRIMARY KEY(shelf_id, book_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE tracks(
                book_id INTEGER NOT NULL REFERENCES books(id) ON DELETE CASCADE,
                idx INTEGER NOT NULL,
                path TEXT NOT NULL,
                title TEXT NOT NULL,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(book_id, idx)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE bookmarks(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                book_id INTEGER NOT NULL REFERENCES books(id) ON DELETE CASCADE,
                position TEXT NOT NULL,
                label TEXT NOT NULL,
                progress REAL NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
}

/**
 * Single source of truth for the library. Shared by the UI and the audio playback service.
 * There are no caps on the number of books, shelves, or books per shelf.
 */
class BookRepository private constructor(context: Context) {

    companion object {
        @Volatile
        private var instance: BookRepository? = null

        fun get(context: Context): BookRepository =
            instance ?: synchronized(this) {
                instance ?: BookRepository(context.applicationContext).also { instance = it }
            }
    }

    private val appContext = context.applicationContext
    private val helper = BookDatabase(appContext)
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _books = MutableStateFlow<List<Book>>(emptyList())
    val books: StateFlow<List<Book>> = _books.asStateFlow()

    private val _shelves = MutableStateFlow<List<Shelf>>(emptyList())
    val shelves: StateFlow<List<Shelf>> = _shelves.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val db = helper.readableDatabase
        val bookList = db.rawQuery("SELECT * FROM books", null).use { c ->
            val list = ArrayList<Book>(c.count)
            while (c.moveToNext()) list.add(c.toBook())
            list
        }
        val links = HashMap<Long, MutableList<Long>>()
        db.rawQuery("SELECT shelf_id, book_id FROM shelf_books ORDER BY added_at DESC", null).use { c ->
            while (c.moveToNext()) links.getOrPut(c.getLong(0)) { mutableListOf() }.add(c.getLong(1))
        }
        val shelfList = db.rawQuery(
            "SELECT id, name, created_at FROM shelves ORDER BY name COLLATE NOCASE", null
        ).use { c ->
            val list = ArrayList<Shelf>(c.count)
            while (c.moveToNext()) {
                val id = c.getLong(0)
                list.add(Shelf(id, c.getString(1), c.getLong(2), links[id] ?: emptyList()))
            }
            list
        }
        _books.value = bookList
        _shelves.value = shelfList
        _loaded.value = true
    }

    private fun Cursor.str(name: String): String? {
        val i = getColumnIndexOrThrow(name)
        return if (isNull(i)) null else getString(i)
    }

    private fun Cursor.long(name: String): Long = getLong(getColumnIndexOrThrow(name))

    private fun Cursor.toBook(): Book = Book(
        id = long("id"),
        title = str("title") ?: "Untitled",
        author = str("author") ?: "",
        format = runCatching { BookFormat.valueOf(str("format") ?: "PDF") }.getOrDefault(BookFormat.PDF),
        filePath = str("file_path") ?: "",
        coverPath = str("cover_path"),
        addedAt = long("added_at"),
        lastOpenedAt = long("last_opened_at"),
        progress = getDouble(getColumnIndexOrThrow("progress")).toFloat(),
        position = str("position") ?: "",
        sizeBytes = long("size_bytes"),
        durationMs = long("duration_ms"),
    )

    suspend fun findByHash(hash: String): Long? = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT id FROM books WHERE content_hash = ?", arrayOf(hash)
        ).use { if (it.moveToFirst()) it.getLong(0) else null }
    }

    suspend fun insertBook(
        title: String,
        author: String,
        format: BookFormat,
        filePath: String,
        coverPath: String?,
        sizeBytes: Long,
        hash: String,
        durationMs: Long = 0,
        tracks: List<Track> = emptyList(),
    ): Long = withContext(Dispatchers.IO) {
        val db = helper.writableDatabase
        db.beginTransaction()
        val id: Long
        try {
            id = db.insertOrThrow("books", null, ContentValues().apply {
                put("title", title)
                put("author", author)
                put("format", format.name)
                put("file_path", filePath)
                put("cover_path", coverPath)
                put("added_at", System.currentTimeMillis())
                put("size_bytes", sizeBytes)
                put("duration_ms", durationMs)
                put("content_hash", hash)
            })
            for (t in tracks) {
                db.insertOrThrow("tracks", null, ContentValues().apply {
                    put("book_id", id)
                    put("idx", t.index)
                    put("path", t.path)
                    put("title", t.title)
                    put("duration_ms", t.durationMs)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refresh()
        id
    }

    suspend fun getTracks(bookId: Long): List<Track> = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT idx, path, title, duration_ms FROM tracks WHERE book_id = ? ORDER BY idx",
            arrayOf(bookId.toString())
        ).use { c ->
            val list = ArrayList<Track>(c.count)
            while (c.moveToNext()) list.add(Track(bookId, c.getInt(0), c.getString(1), c.getString(2), c.getLong(3)))
            list
        }
    }

    suspend fun getBookmarks(bookId: Long): List<Bookmark> = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT id, position, label, progress, created_at FROM bookmarks WHERE book_id = ? ORDER BY progress",
            arrayOf(bookId.toString())
        ).use { c ->
            val list = ArrayList<Bookmark>(c.count)
            while (c.moveToNext()) {
                list.add(Bookmark(c.getLong(0), bookId, c.getString(1), c.getString(2), c.getDouble(3).toFloat(), c.getLong(4)))
            }
            list
        }
    }

    suspend fun addBookmark(bookId: Long, position: String, label: String, progress: Float) = withContext(Dispatchers.IO) {
        helper.writableDatabase.insertOrThrow("bookmarks", null, ContentValues().apply {
            put("book_id", bookId)
            put("position", position)
            put("label", label)
            put("progress", progress.toDouble())
            put("created_at", System.currentTimeMillis())
        })
    }

    suspend fun deleteBookmark(id: Long) = withContext(Dispatchers.IO) {
        helper.writableDatabase.delete("bookmarks", "id = ?", arrayOf(id.toString()))
    }

    suspend fun saveProgress(id: Long, progress: Float, position: String) = withContext(Dispatchers.IO) {
        val p = progress.coerceIn(0f, 1f)
        helper.writableDatabase.update(
            "books",
            ContentValues().apply {
                put("progress", p.toDouble())
                put("position", position)
            },
            "id = ?", arrayOf(id.toString())
        )
        _books.update { list -> list.map { if (it.id == id) it.copy(progress = p, position = position) else it } }
    }

    /** Fire-and-forget save that survives the caller being destroyed. */
    fun saveProgressAsync(id: Long, progress: Float, position: String) {
        backgroundScope.launch { saveProgress(id, progress, position) }
    }

    suspend fun markOpened(id: Long) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        helper.writableDatabase.update(
            "books", ContentValues().apply { put("last_opened_at", now) },
            "id = ?", arrayOf(id.toString())
        )
        _books.update { list -> list.map { if (it.id == id) it.copy(lastOpenedAt = now) else it } }
    }

    suspend fun updateDetails(id: Long, title: String, author: String) = withContext(Dispatchers.IO) {
        helper.writableDatabase.update(
            "books",
            ContentValues().apply {
                put("title", title)
                put("author", author)
            },
            "id = ?", arrayOf(id.toString())
        )
        refresh()
    }

    suspend fun deleteBook(book: Book) = withContext(Dispatchers.IO) {
        helper.writableDatabase.delete("books", "id = ?", arrayOf(book.id.toString()))
        File(book.filePath).deleteRecursively()
        book.coverPath?.let { File(it).delete() }
        File(appContext.filesDir, "epub/${book.id}").deleteRecursively()
        refresh()
    }

    suspend fun createShelf(name: String): Long = withContext(Dispatchers.IO) {
        val id = helper.writableDatabase.insertOrThrow("shelves", null, ContentValues().apply {
            put("name", name)
            put("created_at", System.currentTimeMillis())
        })
        refresh()
        id
    }

    suspend fun renameShelf(id: Long, name: String) = withContext(Dispatchers.IO) {
        helper.writableDatabase.update(
            "shelves", ContentValues().apply { put("name", name) },
            "id = ?", arrayOf(id.toString())
        )
        refresh()
    }

    suspend fun deleteShelf(id: Long) = withContext(Dispatchers.IO) {
        helper.writableDatabase.delete("shelves", "id = ?", arrayOf(id.toString()))
        refresh()
    }

    /** Puts the book on exactly these shelves. */
    suspend fun setBookShelves(bookId: Long, shelfIds: Set<Long>) = withContext(Dispatchers.IO) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val current = db.rawQuery(
                "SELECT shelf_id FROM shelf_books WHERE book_id = ?", arrayOf(bookId.toString())
            ).use { c ->
                val s = HashSet<Long>()
                while (c.moveToNext()) s.add(c.getLong(0))
                s
            }
            for (old in current - shelfIds) {
                db.delete("shelf_books", "shelf_id = ? AND book_id = ?", arrayOf(old.toString(), bookId.toString()))
            }
            val now = System.currentTimeMillis()
            for (new in shelfIds - current) {
                db.insertWithOnConflict("shelf_books", null, ContentValues().apply {
                    put("shelf_id", new)
                    put("book_id", bookId)
                    put("added_at", now)
                }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refresh()
    }

    suspend fun addBooksToShelf(shelfId: Long, bookIds: Collection<Long>) = withContext(Dispatchers.IO) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            for (b in bookIds) {
                db.insertWithOnConflict("shelf_books", null, ContentValues().apply {
                    put("shelf_id", shelfId)
                    put("book_id", b)
                    put("added_at", now)
                }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refresh()
    }

    suspend fun removeFromShelf(shelfId: Long, bookId: Long) = withContext(Dispatchers.IO) {
        helper.writableDatabase.delete(
            "shelf_books", "shelf_id = ? AND book_id = ?",
            arrayOf(shelfId.toString(), bookId.toString())
        )
        refresh()
    }
}
