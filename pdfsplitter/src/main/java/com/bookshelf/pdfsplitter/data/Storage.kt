package com.bookshelf.pdfsplitter.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** A PDF the app wrote. */
data class SavedFile(val uri: Uri, val name: String, val pages: Int, val bytes: Long, val overLimit: Boolean = false)

/** Info about a PDF the person picked or shared. */
data class PickedInfo(val displayName: String?, val size: Long?)

object Storage {
    const val ROOT_FOLDER = "PdfSplitter"

    /** Where outputs go, as shown to the person: "Download/PdfSplitter/Report". */
    fun shownFolder(sub: String) = "Download/$ROOT_FOLDER/$sub"

    private fun relativePath(sub: String) = "${Environment.DIRECTORY_DOWNLOADS}/$ROOT_FOLDER/$sub"

    fun info(context: Context, uri: Uri): PickedInfo {
        var name: String? = null
        var size: Long? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val s = c.getColumnIndex(OpenableColumns.SIZE)
                        if (n >= 0 && !c.isNull(n)) name = c.getString(n)
                        if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
                    }
                }
        }
        if (name == null) name = uri.lastPathSegment?.substringAfterLast('/')
        return PickedInfo(name, size)
    }

    /**
     * Copies the picked PDF into the app's cache, because splitting needs to jump around the
     * file and a shared link may stop working once the other app closes.
     */
    fun copyToCache(context: Context, uri: Uri, expectedSize: Long?): File {
        val dir = File(context.cacheDir, "input").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        if (expectedSize != null && expectedSize > 0 && dir.usableSpace < expectedSize + 20L * 1024 * 1024) {
            throw IOException("Not enough free space on the phone to open this PDF.")
        }
        val target = File(dir, "source.pdf")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Couldn't open that file.")
        input.use { inp -> target.outputStream().use { out -> inp.copyTo(out, 256 * 1024) } }
        if (expectedSize != null && expectedSize > 0 && target.length() < expectedSize) {
            target.delete()
            throw IOException("Only part of the file could be read. Try picking it again.")
        }
        return target
    }

    fun tempDir(context: Context): File = File(context.cacheDir, "pdfbox-temp").apply { mkdirs() }

    /** A new, still hidden, file in Download/PdfSplitter/[sub]. */
    fun create(context: Context, sub: String, fileName: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath(sub))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Couldn't create $fileName in Downloads.")
    }

    fun open(context: Context, uri: Uri): OutputStream =
        context.contentResolver.openOutputStream(uri, "w") ?: throw IOException("Couldn't write to Downloads.")

    /** Makes a finished file visible to other apps. */
    fun publish(context: Context, uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        context.contentResolver.update(uri, values, null, null)
    }

    fun delete(context: Context, uri: Uri) {
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    /** The name Android actually used (it adds " (1)" when the name is taken). */
    fun nameOf(context: Context, uri: Uri, fallback: String): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: fallback
}
