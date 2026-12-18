package com.bookshelf.pdfsplitter.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Small page pictures for the page picker. Android's own renderer can't open password-protected
 * PDFs; [open] returns null then and the picker shows page numbers only.
 */
class Thumbnails private constructor(
    private val fd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) {
    private val lock = Mutex()
    private var closed = false
    private val cache = object : LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    fun cached(page: Int): Bitmap? = cache.get(page)

    /** Renders 1-based [page] about [widthPx] wide. */
    suspend fun render(page: Int, widthPx: Int): Bitmap? {
        cache.get(page)?.let { return it }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                if (closed) return@withLock null
                cache.get(page)?.let { return@withLock it }
                runCatching {
                    renderer.openPage(page - 1).use { p ->
                        val w = widthPx.coerceIn(48, 400)
                        val h = (w.toFloat() * p.height / p.width.coerceAtLeast(1)).toInt().coerceIn(48, 800)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        cache.put(page, bmp)
                        bmp
                    }
                }.getOrNull()
            }
        }
    }

    suspend fun close() {
        lock.withLock {
            if (closed) return
            closed = true
            runCatching { renderer.close() }
            runCatching { fd.close() }
            cache.evictAll()
        }
    }

    companion object {
        fun open(file: File): Thumbnails? {
            val fd = runCatching { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
                ?: return null
            val renderer = runCatching { PdfRenderer(fd) }.getOrElse {
                runCatching { fd.close() }
                return null
            }
            return Thumbnails(fd, renderer)
        }
    }
}
