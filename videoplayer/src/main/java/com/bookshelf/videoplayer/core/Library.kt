package com.bookshelf.videoplayer.core

/** One video on the device (or in the private folder). Plain data so it can be tested on the JVM. */
data class VideoItem(
    val id: Long,
    val uri: String,
    val name: String,
    val path: String?,
    val folderPath: String,
    val folderName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedMs: Long,
    val width: Int,
    val height: Int,
    val relativePath: String? = null,
) {
    /** Key used for resume positions: the file path when known, otherwise the uri. */
    val key: String get() = path ?: uri
}

data class FolderInfo(
    val path: String,
    val name: String,
    val videos: List<VideoItem>,
) {
    val count: Int get() = videos.size
    val totalBytes: Long get() = videos.sumOf { it.sizeBytes }
    val latestMs: Long get() = videos.maxOfOrNull { it.dateAddedMs } ?: 0L
}

enum class SortKey { NAME, DATE, SIZE, LENGTH }

data class SortOrder(val key: SortKey = SortKey.NAME, val ascending: Boolean = true)

object Library {

    fun groupByFolder(videos: List<VideoItem>): List<FolderInfo> =
        videos.groupBy { it.folderPath }
            .map { (path, items) -> FolderInfo(path, items.first().folderName.ifBlank { folderNameOf(path) }, items) }

    fun folderNameOf(path: String): String {
        val trimmed = path.trimEnd('/')
        val name = trimmed.substringAfterLast('/')
        return if (name.isBlank()) "Internal storage" else name
    }

    fun sortVideos(videos: List<VideoItem>, order: SortOrder): List<VideoItem> {
        val cmp: Comparator<VideoItem> = when (order.key) {
            SortKey.NAME -> Comparator { a, b -> naturalCompare(a.name, b.name) }
            SortKey.DATE -> compareBy { it.dateAddedMs }
            SortKey.SIZE -> compareBy { it.sizeBytes }
            SortKey.LENGTH -> compareBy { it.durationMs }
        }
        val tieBreak = Comparator<VideoItem> { a, b -> naturalCompare(a.name, b.name) }
        val full = cmp.then(tieBreak)
        return videos.sortedWith(if (order.ascending) full else full.reversed())
    }

    fun sortFolders(folders: List<FolderInfo>, order: SortOrder): List<FolderInfo> {
        val cmp: Comparator<FolderInfo> = when (order.key) {
            SortKey.NAME -> Comparator { a, b -> naturalCompare(a.name, b.name) }
            SortKey.DATE -> compareBy { it.latestMs }
            SortKey.SIZE -> compareBy { it.totalBytes }
            SortKey.LENGTH -> compareBy { it.count }
        }
        val full = cmp.then { a, b -> naturalCompare(a.name, b.name) }
        return folders.sortedWith(if (order.ascending) full else full.reversed())
    }

    fun search(videos: List<VideoItem>, query: String): List<VideoItem> {
        val q = query.trim()
        if (q.isEmpty()) return videos
        val words = q.lowercase().split(Regex("\\s+"))
        return videos.filter { v ->
            val hay = (v.name + " " + v.folderName).lowercase()
            words.all { hay.contains(it) }
        }
    }

    /**
     * Compares names the way people expect: "Episode 2" before "Episode 10", case ignored.
     */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
                val lenDiff = (i - si) - (j - sj) // fewer leading zeros first
                if (lenDiff != 0) return lenDiff
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        if (rest != 0) return rest
        return a.compareTo(b)
    }

    /** "1080p", "4K" and so on, from the video's size. Empty when the size is unknown. */
    fun qualityLabel(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return ""
        val short = minOf(width, height)
        val long = maxOf(width, height)
        return when {
            short >= 2000 || long >= 3800 -> "4K"
            short >= 1400 || long >= 2500 -> "1440p"
            short >= 1000 || long >= 1900 -> "1080p"
            short >= 700 || long >= 1250 -> "720p"
            short >= 470 -> "480p"
            else -> "${short}p"
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = bytes.toDouble()
        var u = 0
        while (v >= 1000 && u < units.lastIndex) {
            v /= 1000
            u++
        }
        return if (u == 0 || v >= 100) "${v.toLong()} ${units[u]}" else String.format(java.util.Locale.US, "%.1f %s", v, units[u])
    }
}
