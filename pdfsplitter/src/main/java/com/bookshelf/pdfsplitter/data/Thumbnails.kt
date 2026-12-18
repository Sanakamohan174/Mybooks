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
 * Page pictures, small for the page grids and large for the reader. Android's own renderer can't
 * open password-protected PDFs, so those are shown from an unlocked copy in the app's cache;
 * [open] returns null when even that fails, and the screens show page numbers only.
 */
class Thumbnails private constructor(
    private val fd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) {
    private val lock = Mutex()
    private var closed = false
    private val cache = object : LruCache<Long, Bitmap>(cacheBytes()) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }
    /** The widest picture made of each page so far, to show while a sharper one is drawn. */
    private val widest = HashMap<Int, Int>()

    val pageCount: Int get() = renderer.pageCount

    private fun key(page: Int, width: Int) = page.toLong() * 100_000L + width

    fun cached(page: Int, widthPx: Int = SMALL): Bitmap? = cache.get(key(page, bucket(widthPx)))

    /** Any picture of [page] that is still in memory, the sharpest first. */
    fun best(page: Int): Bitmap? = synchronized(widest) { widest[page] }?.let { cache.get(key(page, it)) }

    /** Renders 1-based [page] about [widthPx] wide (rounded, so small zoom changes reuse it). */
    suspend fun render(page: Int, widthPx: Int): Bitmap? {
        val w = bucket(widthPx)
        cache.get(key(page, w))?.let { return it }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                if (closed || page < 1 || page > renderer.pageCount) return@withLock null
                cache.get(key(page, w))?.let { return@withLock it }
                runCatching {
                    renderer.openPage(page - 1).use { p ->
                        val ratio = p.height.toFloat() / p.width.coerceAtLeast(1)
                        var bw = w
                        var bh = (bw * ratio).toInt()
                        // Keep one picture under about 18 MB, even for very long pages.
                        if (bw.toLong() * bh > MAX_PIXELS) {
                            val f = Math.sqrt(MAX_PIXELS.toDouble() / (bw.toLong() * bh))
                            bw = (bw * f).toInt()
                            bh = (bh * f).toInt()
                        }
                        val bmp = Bitmap.createBitmap(bw.coerceAtLeast(16), bh.coerceAtLeast(16), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        cache.put(key(page, w), bmp)
                        synchronized(widest) {
                            val old = widest[page]
                            if (old == null || old <= w || cache.get(key(page, old)) == null) widest[page] = w
                        }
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
        /** Grid tiles are drawn this wide. */
        const val SMALL = 240
        private const val MAX_WIDTH = 2400
        private const val MAX_PIXELS = 4_500_000L

        /** Widths go up in steps, so a pinch doesn't redraw the page at every step. */
        fun bucket(widthPx: Int): Int = when {
            widthPx <= SMALL -> SMALL
            else -> (((widthPx + 299) / 300) * 300).coerceAtMost(MAX_WIDTH)
        }

        private fun cacheBytes(): Int =
            (Runtime.getRuntime().maxMemory() / 5).coerceIn(24L * 1024 * 1024, 160L * 1024 * 1024).toInt()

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
