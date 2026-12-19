package com.bookshelf.videoplayer.data

import android.content.Context
import android.content.SharedPreferences
import com.bookshelf.videoplayer.core.SortKey
import com.bookshelf.videoplayer.core.SortOrder

/** What happens to a playing video when you press Home or switch apps. */
enum class LeaveMode { PIP, BACKGROUND, PAUSE }

object AppSettings {
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    var hardwareDecoding: Boolean
        get() = prefs.getBoolean("hw", true)
        set(v) = prefs.edit().putBoolean("hw", v).apply()

    var leaveMode: LeaveMode
        get() = runCatching { LeaveMode.valueOf(prefs.getString("leave", null) ?: "PIP") }.getOrDefault(LeaveMode.PIP)
        set(v) = prefs.edit().putString("leave", v.name).apply()

    var autoPlayNext: Boolean
        get() = prefs.getBoolean("autonext", true)
        set(v) = prefs.edit().putBoolean("autonext", v).apply()

    var resumePlayback: Boolean
        get() = prefs.getBoolean("resume", true)
        set(v) = prefs.edit().putBoolean("resume", v).apply()

    /** Seconds jumped by a double tap. */
    var doubleTapSeconds: Int
        get() = prefs.getInt("dtseek", 10)
        set(v) = prefs.edit().putInt("dtseek", v).apply()

    var volumeBoost: Boolean
        get() = prefs.getBoolean("boost", true)
        set(v) = prefs.edit().putBoolean("boost", v).apply()

    /** Subtitle size in percent (VLC's text scale). */
    var subtitleScale: Int
        get() = prefs.getInt("subscale", 100)
        set(v) = prefs.edit().putInt("subscale", v).apply()

    var rememberBrightness: Boolean
        get() = prefs.getBoolean("keepbright", false)
        set(v) = prefs.edit().putBoolean("keepbright", v).apply()

    var savedBrightness: Float
        get() = prefs.getFloat("bright", -1f)
        set(v) = prefs.edit().putFloat("bright", v).apply()

    var showHidden: Boolean
        get() = prefs.getBoolean("hidden", false)
        set(v) = prefs.edit().putBoolean("hidden", v).apply()

    var sortOrder: SortOrder
        get() = SortOrder(
            runCatching { SortKey.valueOf(prefs.getString("sortkey", null) ?: "NAME") }.getOrDefault(SortKey.NAME),
            prefs.getBoolean("sortasc", true),
        )
        set(v) = prefs.edit().putString("sortkey", v.key.name).putBoolean("sortasc", v.ascending).apply()

    var foldersView: Boolean
        get() = prefs.getBoolean("foldersview", true)
        set(v) = prefs.edit().putBoolean("foldersview", v).apply()
}
