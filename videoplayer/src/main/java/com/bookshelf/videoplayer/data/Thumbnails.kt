package com.bookshelf.videoplayer.data

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.net.Uri
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Small video thumbnails, kept in memory only (private ones are never written to disk). */
object Thumbnails {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 10).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val gate = Semaphore(4)
    private val size = Size(384, 216)

    fun cached(key: String): Bitmap? = cache.get(key)

    suspend fun forUri(context: Context, uri: String): Bitmap? = load(uri) {
        context.contentResolver.loadThumbnail(Uri.parse(uri), size, null)
    }

    suspend fun forFile(file: File): Bitmap? = load(file.absolutePath) {
        ThumbnailUtils.createVideoThumbnail(file, size, null)
    }

    private suspend fun load(key: String, block: () -> Bitmap?): Bitmap? {
        cache.get(key)?.let { return it }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                cache.get(key) ?: runCatching(block).getOrNull()?.also { cache.put(key, it) }
            }
        }
    }

    fun clear() = cache.evictAll()
}
