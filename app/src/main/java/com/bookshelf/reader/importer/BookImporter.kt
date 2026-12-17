package com.bookshelf.reader.importer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.bookshelf.reader.data.BookFormat
import com.bookshelf.reader.data.BookRepository
import com.bookshelf.reader.data.Track
import com.bookshelf.reader.epub.EpubParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

class BookImporter(private val context: Context, private val repo: BookRepository) {

    sealed interface Result {
        data class Imported(val id: Long, val title: String) : Result
        data class Duplicate(val id: Long) : Result
        data class Failed(val name: String, val reason: String) : Result
    }

    private val audioExtensions = setOf("mp3", "m4a", "m4b", "aac", "ogg", "oga", "opus", "flac", "wav", "wma", "amr", "3gp", "mka", "webm")

    // ---------------------------------------------------------------- PDF / EPUB

    suspend fun importBook(uri: Uri): Result = withContext(Dispatchers.IO) {
        val name = displayName(uri) ?: uri.lastPathSegment ?: "Untitled"
        try {
            importBookInternal(uri, name)
        } catch (e: Exception) {
            Result.Failed(name, e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun importBookInternal(uri: Uri, name: String): Result {
        val booksDir = File(context.filesDir, "books").apply { mkdirs() }
        val expected = reportedSize(uri)
        if (expected != null && expected > 0) {
            val free = booksDir.usableSpace
            if (free in 1 until expected + 20L * 1024 * 1024) {
                return Result.Failed(name, EpubParser.notEnoughSpace(expected, free, "add this book").message!!)
            }
        }
        val tmp = File(booksDir, "import-${UUID.randomUUID()}.tmp")
        return try {
            importCopied(uri, name, booksDir, tmp, expected)
        } catch (e: Exception) {
            tmp.delete() // never keep a half-copied file
            if (EpubParser.isOutOfSpace(e)) {
                Result.Failed(name, "Not enough free storage to add this book. Free some space and try again.")
            } else {
                throw e
            }
        }
    }

    private suspend fun importCopied(uri: Uri, name: String, booksDir: File, tmp: File, expected: Long?): Result {
        val digest = MessageDigest.getInstance("SHA-256")
        val size = copyWithDigest(uri, tmp, digest) ?: return Result.Failed(name, "Can't open file")
        if (expected != null && expected > 0 && size < expected) {
            tmp.delete()
            return Result.Failed(name, "The file didn't copy completely ($size of $expected bytes). Please try again.")
        }
        val hash = digest.hex()

        repo.findByHash(hash)?.let {
            tmp.delete()
            return Result.Duplicate(it)
        }
        val format = detectFormat(tmp) ?: run {
            tmp.delete()
            return Result.Failed(name, "Not a PDF or EPUB file")
        }

        val key = UUID.randomUUID().toString()
        val dest = File(booksDir, "$key.${format.name.lowercase()}")
        if (!tmp.renameTo(dest)) {
            try {
                tmp.copyTo(dest, overwrite = true)
            } catch (e: Exception) {
                dest.delete()
                throw e
            }
            tmp.delete()
        }
        val coverFile = File(coversDir(), "$key.jpg")
        var title = name.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { "Untitled" }
        var author = ""
        var cover: String? = null

        when (format) {
            BookFormat.PDF -> if (renderPdfCover(dest, coverFile)) cover = coverFile.path
            BookFormat.EPUB -> {
                // Reject a file whose package can't be read by any means; other damage is handled when reading.
                val (pkg, bytes) = try {
                    EpubParser.readMetadata(dest)
                } catch (e: Exception) {
                    dest.delete()
                    return Result.Failed(name, e.message ?: "This EPUB file is damaged")
                }
                if (pkg.spine.isEmpty()) {
                    dest.delete()
                    return Result.Failed(name, "This EPUB has no chapters listed")
                }
                pkg.title?.let { title = it }
                pkg.author?.let { author = it }
                if (bytes != null && runCatching { saveCover(bytes, coverFile) }.getOrDefault(false)) cover = coverFile.path
            }
            BookFormat.AUDIO -> Unit
        }

        val id = try {
            repo.insertBook(title, author, format, dest.path, cover, size, hash)
        } catch (e: Exception) {
            dest.delete()
            coverFile.delete()
            throw e
        }
        return Result.Imported(id, title)
    }

    // ---------------------------------------------------------------- Audiobooks

    /** All the given files become ONE audiobook, played in natural filename order. */
    suspend fun importAudiobook(uris: List<Uri>, folderName: String? = null): Result = withContext(Dispatchers.IO) {
        val label = folderName ?: "Audiobook"
        try {
            importAudiobookInternal(uris, folderName)
        } catch (e: Exception) {
            Result.Failed(label, e.message ?: e.javaClass.simpleName)
        }
    }

    /** Imports every audio file directly inside a folder picked with the system folder picker. */
    suspend fun importAudioFolder(treeUri: Uri): Result = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val folderName = resolver.query(
                DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId),
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
            )?.use { if (it.moveToFirst()) it.getString(0) else null }

            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            val files = mutableListOf<Uri>()
            resolver.query(
                children,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val docId = c.getString(0)
                    val n = c.getString(1) ?: ""
                    val mime = c.getString(2) ?: ""
                    if (mime.startsWith("audio/") || n.substringAfterLast('.', "").lowercase() in audioExtensions) {
                        files.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, docId))
                    }
                }
            }
            if (files.isEmpty()) return@withContext Result.Failed(folderName ?: "Folder", "No audio files in this folder")
            importAudiobookInternal(files, folderName)
        } catch (e: Exception) {
            Result.Failed("Folder", e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun importAudiobookInternal(uris: List<Uri>, folderName: String?): Result {
        if (uris.isEmpty()) return Result.Failed(folderName ?: "Audiobook", "No files selected")
        val named = uris.map { it to (displayName(it) ?: it.lastPathSegment ?: "track") }
            .sortedWith { a, b -> naturalCompare(a.second, b.second) }

        val label = folderName ?: named.first().second
        val audioRoot = File(context.filesDir, "audio").apply { mkdirs() }
        // A multi-GB folder must fit before copying starts.
        val sizes = named.map { reportedSize(it.first) }
        val expectedTotal = sizes.sumOf { it ?: 0L }
        val free = audioRoot.usableSpace
        if (expectedTotal > 0 && free in 1 until expectedTotal + 20L * 1024 * 1024) {
            return Result.Failed(label, EpubParser.notEnoughSpace(expectedTotal, free, "add this audiobook").message!!)
        }

        val key = UUID.randomUUID().toString()
        val dir = File(audioRoot, key).apply { mkdirs() }
        return try {
            importAudioFiles(named, sizes, dir, key, folderName, label)
        } catch (e: Exception) {
            dir.deleteRecursively() // never keep a half-copied audiobook
            if (EpubParser.isOutOfSpace(e)) {
                Result.Failed(label, "Not enough free storage to add this audiobook. Free some space and try again.")
            } else {
                throw e
            }
        }
    }

    private suspend fun importAudioFiles(
        named: List<Pair<Uri, String>>,
        sizes: List<Long?>,
        dir: File,
        key: String,
        folderName: String?,
        label: String,
    ): Result {
        val digest = MessageDigest.getInstance("SHA-256")
        var totalSize = 0L
        val copied = mutableListOf<Pair<File, String>>()
        named.forEachIndexed { i, (uri, name) ->
            val safe = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(80)
            val out = File(dir, "%04d_%s".format(i, safe))
            val size = copyWithDigest(uri, out, digest)
            val expected = sizes[i]
            if (size != null && expected != null && expected > 0 && size < expected) {
                throw java.io.IOException("\"$name\" didn't copy completely ($size of $expected bytes). Please try again.")
            }
            if (size != null) {
                totalSize += size
                copied.add(out to name)
            }
        }
        val hash = "audio:" + digest.hex()
        repo.findByHash(hash)?.let {
            dir.deleteRecursively()
            return Result.Duplicate(it)
        }

        var album: String? = null
        var artist: String? = null
        var picture: ByteArray? = null
        val tracks = mutableListOf<Track>()
        for ((file, originalName) in copied) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(file.path)
                val duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (duration <= 0L && mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null) {
                    file.delete()
                    continue
                }
                if (album == null) album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.ifEmpty { null }
                if (artist == null) {
                    artist = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                        ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR))?.trim()?.ifEmpty { null }
                }
                if (picture == null) picture = mmr.embeddedPicture
                val trackTitle = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.ifEmpty { null }
                    ?: originalName.substringBeforeLast('.')
                tracks.add(Track(0, tracks.size, file.path, trackTitle, duration))
            } catch (e: Exception) {
                file.delete()
            } finally {
                runCatching { mmr.release() }
            }
        }
        if (tracks.isEmpty()) {
            dir.deleteRecursively()
            return Result.Failed(label, "No playable audio found")
        }

        val title = album
            ?: folderName
            ?: if (tracks.size == 1) named.first().second.substringBeforeLast('.') else tracks.first().title
        var cover: String? = null
        val coverFile = File(coversDir(), "$key.jpg")
        picture?.let { if (saveCover(it, coverFile)) cover = coverFile.path }
        picture = null // can be several MB; let it go before the database write

        val id = repo.insertBook(
            title = title,
            author = artist ?: "",
            format = BookFormat.AUDIO,
            filePath = dir.path,
            coverPath = cover,
            sizeBytes = totalSize,
            hash = hash,
            durationMs = tracks.sumOf { it.durationMs },
            tracks = tracks,
        )
        return Result.Imported(id, title)
    }

    // ---------------------------------------------------------------- helpers

    private fun coversDir() = File(context.filesDir, "covers").apply { mkdirs() }

    private fun MessageDigest.hex(): String = digest().joinToString("") { "%02x".format(it) }

    private fun copyWithDigest(uri: Uri, dest: File, digest: MessageDigest): Long? {
        val input = context.contentResolver.openInputStream(uri) ?: return null
        var total = 0L
        input.use { ins ->
            dest.outputStream().buffered().use { out ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                    total += n
                }
            }
        }
        return total
    }

    /** File size as the provider reports it, if it does. */
    private fun reportedSize(uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }
    }.getOrNull()

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    /** Entry names read from the local headers, for zips that Android's ZipFile won't open. */
    private fun zipNamesByStreaming(file: File): List<String> {
        val names = mutableListOf<String>()
        runCatching {
            ZipInputStream(file.inputStream().buffered()).use { zis ->
                while (true) {
                    val e = runCatching { zis.nextEntry }.getOrNull() ?: break
                    names.add(e.name)
                }
            }
        }
        return names
    }

    private fun detectFormat(file: File): BookFormat? {
        val head = ByteArray(1024)
        val n = file.inputStream().use { it.read(head) }
        if (n < 4) return null
        val text = String(head, 0, n, Charsets.ISO_8859_1)
        if (text.contains("%PDF-")) return BookFormat.PDF
        if (head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
            val names = runCatching {
                ZipFile(file).use { z -> z.entries().asSequence().map { it.name }.toList() }
            }.getOrNull() ?: zipNamesByStreaming(file)
            return if (names.any { it == "META-INF/container.xml" || it.endsWith(".opf", true) }) BookFormat.EPUB else null
        }
        return null
    }

    private fun renderPdfCover(pdf: File, out: File): Boolean = try {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount == 0) return false
                renderer.openPage(0).use { page ->
                    val w = 480
                    val h = (w.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 1600)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    bmp.recycle()
                    true
                }
            }
        }
    } catch (e: Exception) {
        false // encrypted or damaged PDFs fall back to a generated cover
    }

    private fun saveCover(bytes: ByteArray, out: File): Boolean = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outHeight / (sample * 2) >= 700 && bounds.outWidth / (sample * 2) >= 450) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        if (bmp == null) {
            false
        } else {
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bmp.recycle()
            true
        }
    } catch (e: Exception) {
        false
    }

    companion object {
        /** "Chapter 2" sorts before "Chapter 10". */
        fun naturalCompare(a: String, b: String): Int {
            val re = Regex("\\d+|\\D+")
            val pa = re.findAll(a.lowercase()).map { it.value }.toList()
            val pb = re.findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(pa.size, pb.size)) {
                val x = pa[i]
                val y = pb[i]
                val c = if (x[0].isDigit() && y[0].isDigit()) {
                    val nx = x.trimStart('0')
                    val ny = y.trimStart('0')
                    if (nx.length != ny.length) nx.length - ny.length else nx.compareTo(ny)
                } else {
                    x.compareTo(y)
                }
                if (c != 0) return c
            }
            return pa.size - pb.size
        }
    }
}
