package com.bookshelf.videoplayer.data

import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.content.SharedPreferences
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.bookshelf.videoplayer.core.PinHasher
import com.bookshelf.videoplayer.core.PrivateEntry
import com.bookshelf.videoplayer.core.PrivateIndex
import com.bookshelf.videoplayer.core.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The private folder. Videos moved here are copied into the app's own storage, which galleries,
 * file managers and other apps can't see, and the original is deleted. Moving a video out puts it
 * back into the phone's Movies (or its old DCIM/Movies/Pictures folder).
 */
object PrivateVault {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val dir: File by lazy { File(app.filesDir, "private_videos").apply { mkdirs() } }
    private val indexFile: File by lazy { File(dir, "index.json") }

    private val _entries = MutableStateFlow<List<PrivateEntry>>(emptyList())
    val entries: StateFlow<List<PrivateEntry>> get() = _entries

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("vault", Context.MODE_PRIVATE)
        reload()
    }

    fun fileOf(entry: PrivateEntry) = File(dir, entry.storedName)

    private fun reload() {
        val list = PrivateIndex.fromJson(runCatching { indexFile.readText() }.getOrNull())
        _entries.value = list.filter { fileOf(it).exists() }
    }

    @Synchronized
    private fun save(list: List<PrivateEntry>) {
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(PrivateIndex.toJson(list))
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(PrivateIndex.toJson(list))
            tmp.delete()
        }
        _entries.value = list
    }

    // ------------------------------------------------------------ PIN and fingerprint

    val hasPin: Boolean get() = prefs.getString("hash", null) != null

    fun setPin(pin: String) {
        require(PinHasher.isValidPin(pin))
        val salt = PinHasher.newSalt()
        prefs.edit()
            .putString("salt", salt)
            .putString("hash", PinHasher.hash(pin, salt))
            .putInt("iter", PinHasher.ITERATIONS)
            .putInt("len", pin.length)
            .apply()
    }

    /** Number of digits in the PIN, so the lock screen can check it as soon as it is typed. */
    val pinLength: Int get() = prefs.getInt("len", 0)

    fun checkPin(pin: String): Boolean = PinHasher.verify(
        pin,
        prefs.getString("salt", "") ?: "",
        prefs.getString("hash", "") ?: "",
        prefs.getInt("iter", PinHasher.ITERATIONS),
    )

    var fingerprintEnabled: Boolean
        get() = prefs.getBoolean("bio", false)
        set(v) = prefs.edit().putBoolean("bio", v).apply()

    // ------------------------------------------------------------ moving in

    class MoveInResult(
        val added: List<PrivateEntry>,
        /** Originals Android wants you to confirm deleting (videos made by other apps). */
        val needsConfirm: List<Pair<Uri, PrivateEntry>>,
        val failed: List<String>,
        val message: String? = null,
    )

    suspend fun moveIn(items: List<VideoItem>, onProgress: (Float) -> Unit): MoveInResult = withContext(Dispatchers.IO) {
        val total = items.sumOf { it.sizeBytes.coerceAtLeast(1) }
        if (dir.usableSpace < total + 64L * 1024 * 1024) {
            return@withContext MoveInResult(emptyList(), emptyList(), items.map { it.name },
                "Not enough free space to move these videos (needs ${com.bookshelf.videoplayer.core.Library.formatSize(total)}).")
        }
        val taken = _entries.value.map { it.storedName }.toMutableSet()
        val added = ArrayList<PrivateEntry>()
        val confirm = ArrayList<Pair<Uri, PrivateEntry>>()
        val failed = ArrayList<String>()
        var done = 0L
        for (item in items) {
            val stored = PrivateIndex.uniqueStoredName(item.name, taken)
            val part = File(dir, "$stored.part")
            val target = File(dir, stored)
            val uri = Uri.parse(item.uri)
            try {
                val input = app.contentResolver.openInputStream(uri) ?: throw IOException("can't open")
                input.use { inp ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress((done.toFloat() / total).coerceAtMost(1f))
                        }
                    }
                }
                if (item.sizeBytes > 0 && part.length() != item.sizeBytes) throw IOException("copy incomplete")
                if (!part.renameTo(target)) throw IOException("rename failed")
            } catch (e: Exception) {
                part.delete()
                failed += item.name
                continue
            }
            taken += stored
            val entry = PrivateEntry(
                storedName = stored,
                displayName = item.name,
                originalRelativePath = item.relativePath,
                sizeBytes = target.length(),
                durationMs = item.durationMs,
                width = item.width,
                height = item.height,
                addedAtMs = System.currentTimeMillis(),
            )
            added += entry
            // Videos this app saved itself can be deleted directly; others need Android's confirmation.
            val deleted = try {
                app.contentResolver.delete(uri, null, null) > 0
            } catch (e: SecurityException) {
                false
            }
            if (!deleted) confirm += uri to entry
            // Resume position follows the video, under its new private name.
            ResumeStore.remove(item.key)
        }
        save(_entries.value + added)
        MoveInResult(added, confirm, failed)
    }

    /** The system dialog that asks you to allow deleting the originals. */
    fun deleteRequest(uris: List<Uri>): IntentSender =
        MediaStore.createDeleteRequest(app.contentResolver, uris).intentSender

    /** You said no to deleting the originals: remove the private copies again so nothing is doubled. */
    suspend fun undoMoveIn(entries: List<PrivateEntry>) = withContext(Dispatchers.IO) {
        entries.forEach { fileOf(it).delete() }
        val names = entries.map { it.storedName }.toSet()
        save(_entries.value.filterNot { it.storedName in names })
    }

    // ------------------------------------------------------------ moving out

    suspend fun moveOut(list: List<PrivateEntry>, onProgress: (Float) -> Unit): Int = withContext(Dispatchers.IO) {
        val total = list.sumOf { it.sizeBytes.coerceAtLeast(1) }
        var done = 0L
        var restored = 0
        val remaining = _entries.value.toMutableList()
        for (entry in list) {
            val src = fileOf(entry)
            if (!src.exists()) {
                remaining.removeAll { it.storedName == entry.storedName }
                continue
            }
            val uri = insertPublic(entry) ?: continue
            try {
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    src.inputStream().use { inp ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress((done.toFloat() / total).coerceAtMost(1f))
                        }
                    }
                } ?: throw IOException("can't write")
                app.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                src.delete()
                ResumeStore.remove(src.absolutePath)
                remaining.removeAll { it.storedName == entry.storedName }
                restored++
            } catch (e: Exception) {
                runCatching { app.contentResolver.delete(uri, null, null) }
            }
        }
        save(remaining)
        restored
    }

    private fun insertPublic(entry: PrivateEntry): Uri? {
        val ext = entry.displayName.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        fun values(folder: String) = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, entry.displayName)
            put(MediaStore.Video.Media.MIME_TYPE, mime)
            put(MediaStore.Video.Media.RELATIVE_PATH, folder)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        return runCatching { app.contentResolver.insert(collection, values(PrivateIndex.restoreFolder(entry.originalRelativePath))) }.getOrNull()
            ?: runCatching { app.contentResolver.insert(collection, values(PrivateIndex.DEFAULT_RESTORE)) }.getOrNull()
    }

    suspend fun deleteForever(list: List<PrivateEntry>) = withContext(Dispatchers.IO) {
        list.forEach {
            ResumeStore.remove(fileOf(it).absolutePath)
            fileOf(it).delete()
        }
        val names = list.map { it.storedName }.toSet()
        save(_entries.value.filterNot { it.storedName in names })
    }
}
