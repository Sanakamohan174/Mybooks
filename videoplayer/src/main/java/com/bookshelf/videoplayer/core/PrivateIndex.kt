package com.bookshelf.videoplayer.core

import org.json.JSONArray
import org.json.JSONObject

/** A video kept in the private folder. */
data class PrivateEntry(
    val storedName: String,
    val displayName: String,
    val originalRelativePath: String?,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val addedAtMs: Long,
)

/** The private folder's list of videos, saved as a small JSON file next to them. */
object PrivateIndex {

    fun toJson(entries: List<PrivateEntry>): String {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("stored", e.storedName)
                    .put("name", e.displayName)
                    .put("from", e.originalRelativePath ?: "")
                    .put("size", e.sizeBytes)
                    .put("duration", e.durationMs)
                    .put("w", e.width)
                    .put("h", e.height)
                    .put("added", e.addedAtMs)
            )
        }
        return JSONObject().put("version", 1).put("videos", arr).toString()
    }

    fun fromJson(text: String?): List<PrivateEntry> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONObject(text).optJSONArray("videos") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val stored = o.optString("stored")
                if (stored.isEmpty()) return@mapNotNull null
                PrivateEntry(
                    storedName = stored,
                    displayName = o.optString("name").ifEmpty { stored },
                    originalRelativePath = o.optString("from").ifEmpty { null },
                    sizeBytes = o.optLong("size"),
                    durationMs = o.optLong("duration"),
                    width = o.optInt("w"),
                    height = o.optInt("h"),
                    addedAtMs = o.optLong("added"),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** A file name inside the private folder that does not clash with [taken]. Keeps the extension. */
    fun uniqueStoredName(displayName: String, taken: Set<String>): String {
        val safe = displayName.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().ifEmpty { "video" }
        if (safe !in taken) return safe
        val dot = safe.lastIndexOf('.')
        val base = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ""
        var n = 2
        while ("$base ($n)$ext" in taken) n++
        return "$base ($n)$ext"
    }

    /**
     * Folder (relative to shared storage) to put a video back into. Android only lets apps add videos
     * under DCIM, Movies or Pictures, so anything else goes to Movies/Cine Player.
     */
    fun restoreFolder(originalRelativePath: String?): String {
        val p = originalRelativePath?.trim()?.trimStart('/')
        if (p.isNullOrEmpty()) return DEFAULT_RESTORE
        val top = p.substringBefore('/')
        return if (top in setOf("DCIM", "Movies", "Pictures")) (if (p.endsWith("/")) p else "$p/") else DEFAULT_RESTORE
    }

    const val DEFAULT_RESTORE = "Movies/Cine Player/"
}
