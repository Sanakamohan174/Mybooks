package com.bookshelf.reader.data

enum class BookFormat { PDF, EPUB, AUDIO }

data class Book(
    val id: Long,
    val title: String,
    val author: String,
    val format: BookFormat,
    /** File path for PDF/EPUB, folder path for audiobooks. */
    val filePath: String,
    val coverPath: String?,
    val addedAt: Long,
    val lastOpenedAt: Long,
    val progress: Float,
    /** PDF: page index. EPUB: "chapter:scrollFraction". AUDIO: "trackIndex:positionMs". */
    val position: String,
    val sizeBytes: Long,
    /** Total length for audiobooks, 0 otherwise. */
    val durationMs: Long,
) {
    val isFinished: Boolean get() = progress >= 0.99f
    val isAudio: Boolean get() = format == BookFormat.AUDIO
}

data class Track(
    val bookId: Long,
    val index: Int,
    val path: String,
    val title: String,
    val durationMs: Long,
)

data class Bookmark(
    val id: Long,
    val bookId: Long,
    val position: String,
    val label: String,
    val progress: Float,
    val createdAt: Long,
)

data class Shelf(
    val id: Long,
    val name: String,
    val createdAt: Long,
    /** Newest first. No limit on how many books a shelf holds. */
    val bookIds: List<Long>,
)

enum class SortOrder(val label: String) {
    RECENT("Recently opened"),
    ADDED("Recently added"),
    TITLE("Title"),
    AUTHOR("Author"),
}
