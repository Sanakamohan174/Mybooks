package com.bookshelf.videoplayer

import android.app.Application
import com.bookshelf.videoplayer.data.AppSettings
import com.bookshelf.videoplayer.data.ResumeStore

class VideoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)
        ResumeStore.init(this)
        com.bookshelf.videoplayer.data.PrivateVault.init(this)
        com.bookshelf.videoplayer.player.PlayerEngine.init(this)
        com.bookshelf.videoplayer.player.PlayerEngine.warmUpFontCache(this)
    }
}
