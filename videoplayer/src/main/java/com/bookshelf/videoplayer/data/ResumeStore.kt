package com.bookshelf.videoplayer.data

import android.content.Context
import android.content.SharedPreferences
import com.bookshelf.videoplayer.core.ResumeEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Remembers where you stopped in each video. */
object ResumeStore {
    private lateinit var prefs: SharedPreferences
    private val _version = MutableStateFlow(0)

    /** Bumps whenever a position changes, so lists can redraw their progress bars. */
    val version: StateFlow<Int> get() = _version

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("resume", Context.MODE_PRIVATE)
    }

    fun get(key: String): ResumeEntry? = ResumeEntry.decode(prefs.getString(key, null))

    fun put(key: String, entry: ResumeEntry) {
        prefs.edit().putString(key, entry.encode()).apply()
        _version.value++
    }

    fun remove(key: String) {
        prefs.edit().remove(key).apply()
        _version.value++
    }

    fun all(): Map<String, ResumeEntry> =
        prefs.all.mapNotNull { (k, v) -> ResumeEntry.decode(v as? String)?.let { k to it } }.toMap()

    /** Videos you started and did not finish, newest first. Private videos never show here. */
    fun continueWatching(limit: Int = 12): List<Pair<String, ResumeEntry>> =
        all().entries
            .filter { !it.value.isPrivate && !it.value.finished && it.value.positionMs >= ResumeEntry.MIN_RESUME_MS }
            .sortedByDescending { it.value.lastPlayedMs }
            .take(limit)
            .map { it.key to it.value }

    fun clearHistory() {
        prefs.edit().clear().apply()
        _version.value++
    }
}
