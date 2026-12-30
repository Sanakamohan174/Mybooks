package com.bookshelf.expenses.data

import android.content.Context
import android.util.Log
import com.bookshelf.expenses.core.AppData
import com.bookshelf.expenses.core.AppDataJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * The one place the app's data lives: a JSON file in the app's private storage, mirrored in a StateFlow.
 * Nothing is sent anywhere. Every change goes through [update] so the screen, the text receiver and the
 * inbox scan never overwrite each other.
 */
class Repository private constructor(context: Context) {
    private val file = File(context.filesDir, "expenses.json")
    private val backup = File(context.filesDir, "expenses.json.bak")
    private val lock = Any()
    private val writeMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _data = MutableStateFlow(load())
    val data: StateFlow<AppData> = _data.asStateFlow()

    val current: AppData get() = _data.value

    private fun load(): AppData {
        for (f in listOf(file, backup)) {
            if (!f.isFile) continue
            try {
                return AppDataJson.decode(f.readText())
            } catch (e: Exception) {
                Log.w(TAG, "could not read ${f.name}", e)
            }
        }
        return AppData()
    }

    /** Applies [change] atomically and saves in the background. Returns the new data. */
    fun update(change: (AppData) -> AppData): AppData {
        val next: AppData
        synchronized(lock) {
            next = change(_data.value)
            if (next === _data.value) return next
            _data.value = next
        }
        scope.launch { save() }
        return next
    }

    /** Like [update], but waits until the file is written (used by the text receiver before the process may die). */
    fun updateNow(change: (AppData) -> AppData): AppData {
        val next = update(change)
        synchronized(lock) { writeFile(_data.value) }
        return next
    }

    fun replaceAll(d: AppData) {
        synchronized(lock) { _data.value = d }
        scope.launch { save() }
    }

    private suspend fun save() = writeMutex.withLock {
        val snapshot = _data.value
        synchronized(lock) { writeFile(snapshot) }
    }

    private fun writeFile(d: AppData) {
        try {
            val tmp = File(file.parentFile, "expenses.json.tmp")
            tmp.writeText(AppDataJson.encode(d))
            if (file.isFile) file.copyTo(backup, overwrite = true)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (e: Exception) {
            Log.e(TAG, "save failed", e)
        }
    }

    companion object {
        private const val TAG = "ExpenseRepo"
        @Volatile private var instance: Repository? = null
        fun get(context: Context): Repository =
            instance ?: synchronized(this) { instance ?: Repository(context.applicationContext).also { instance = it } }
    }
}
