package com.bookshelf.videoplayer.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.content.ContextCompat
import com.bookshelf.videoplayer.core.PipMath
import com.bookshelf.videoplayer.core.ResumeEntry
import com.bookshelf.videoplayer.data.AppSettings
import com.bookshelf.videoplayer.data.ResumeStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File

/** One thing to play. [path] is set for files on the phone; network streams and shared files only have [uri]. */
data class QueueItem(
    val uri: String,
    val path: String?,
    val title: String,
    val isPrivate: Boolean = false,
) {
    val key: String get() = path ?: uri
}

data class TrackInfo(val id: Int, val name: String)

data class PlayerState(
    val item: QueueItem? = null,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val timeMs: Long = 0,
    val lengthMs: Long = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val rate: Float = 1f,
    val error: String? = null,
    val ended: Boolean = false,
    val hasPrev: Boolean = false,
    val hasNext: Boolean = false,
    /** Above 0 right after a video started from where you left it, so the player can offer "Start over". */
    val resumedFromMs: Long = 0,
    val hwDecoding: Boolean = true,
    val sleepAtElapsedMs: Long = 0,
    val sleepAtEnd: Boolean = false,
    /** Changes whenever audio, video or subtitle tracks change. */
    val tracksVersion: Int = 0,
    val openCount: Int = 0,
    /** Number of video outputs VLC opened (1 while a picture is shown, even before its size is known). */
    val voutCount: Int = 0,
) {
    val hasSize: Boolean get() = videoWidth > 0 && videoHeight > 0
    val hasVideo: Boolean get() = hasSize || voutCount > 0
}

/**
 * The single VLC player the whole app shares. Living outside the screen lets audio keep going in the
 * background and the picture move into picture-in-picture without restarting.
 * Call everything from the main thread.
 */
object PlayerEngine {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())

    private var libVlc: LibVLC? = null
    private var libOptionsKey = ""
    private var player: MediaPlayer? = null
    private var openFd: ParcelFileDescriptor? = null

    private var layout: VLCVideoLayout? = null
    private var viewsAttached = false
    private var videoDisabled = false
    private var pendingOpen: (() -> Unit)? = null
    private var scaleType: MediaPlayer.ScaleType = MediaPlayer.ScaleType.SURFACE_BEST_FIT

    private var queue: List<QueueItem> = emptyList()
    private var index = 0
    private var lastSavedAt = 0L
    private var lastSizeTry = 0L

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> get() = _state

    /** Called when the last video ends (or the sleep timer stops playback), so the screen can close. */
    var onPlaybackFinished: (() -> Unit)? = null

    fun init(context: Context) {
        if (!::app.isInitialized) app = context.applicationContext
    }

    /**
     * VLC builds a font cache the first time it shows subtitles, which can hold up the first video for
     * many seconds. Build it once in the background right after install instead.
     */
    fun warmUpFontCache(context: Context) {
        init(context)
        val prefs = app.getSharedPreferences("vlc", Context.MODE_PRIVATE)
        if (prefs.getInt("fontcache", 0) == LibVLC.FONT_CONFIG_VERSION) return
        Thread {
            runCatching {
                val lib = LibVLC(app, arrayListOf("--no-audio"))
                lib.buildFontCache()
                lib.release()
                prefs.edit().putInt("fontcache", LibVLC.FONT_CONFIG_VERSION).apply()
            }
        }.apply { name = "vlc-font-cache"; priority = Thread.MIN_PRIORITY }.start()
    }

    val hasMedia: Boolean get() = _state.value.item != null && player != null

    val currentQueue: List<QueueItem> get() = queue
    val currentIndex: Int get() = index

    /** Debug builds log who stopped or started playback (helps the device tests explain failures). */
    private fun trace(what: String) {
        if (!::app.isInitialized) return
        val debuggable = (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) android.util.Log.d("CineEngine", what, Throwable("trace"))
    }

    private inline fun update(f: (PlayerState) -> PlayerState) {
        _state.value = f(_state.value)
    }

    // ---------------------------------------------------------------- opening

    /** Plays [items] starting at [start]. With [waitForSurface], waits until the video view is attached. */
    fun playQueue(context: Context, items: List<QueueItem>, start: Int, waitForSurface: Boolean, startAtMs: Long? = null) {
        init(context)
        if (items.isEmpty()) return
        saveProgress()
        queue = items
        index = start.coerceIn(0, items.lastIndex)
        val open = { openCurrent(startAtMs, null) }
        // Wait for this screen's own video view: a closing player screen may still have its view attached.
        if (waitForSurface && (layout == null || layout?.context !== context)) pendingOpen = open else open()
    }

    private fun openCurrent(startAtMs: Long?, hwOverride: Boolean?) {
        val item = queue.getOrNull(index) ?: return
        trace("open ${item.title} at $startAtMs")
        val vlc = ensureLib()
        val mp = ensurePlayer(vlc)
        val media = try {
            buildMedia(vlc, item)
        } catch (e: Exception) {
            null
        }
        if (media == null) {
            update { PlayerState(item = item, error = "This video can't be opened. It may have been moved or deleted.", openCount = it.openCount + 1) }
            return
        }
        val hw = hwOverride ?: AppSettings.hardwareDecoding
        media.setHWDecoderEnabled(hw, false)
        val resumeAt = startAtMs
            ?: if (AppSettings.resumePlayback) ResumeEntry.startPosition(ResumeStore.get(item.key)) else 0L
        if (resumeAt > 0) media.addOption(":start-time=" + (resumeAt / 1000.0))
        mp.media = media
        media.release()
        val keepRate = _state.value.rate
        val old = _state.value
        _state.value = PlayerState(
            item = item,
            timeMs = resumeAt,
            hasPrev = index > 0,
            hasNext = index < queue.lastIndex,
            resumedFromMs = if (startAtMs == null) resumeAt else 0L,
            hwDecoding = hw,
            rate = keepRate,
            sleepAtElapsedMs = old.sleepAtElapsedMs,
            sleepAtEnd = old.sleepAtEnd,
            openCount = old.openCount + 1,
        )
        lastSavedAt = resumeAt
        mp.play()
        if (keepRate != 1f) mp.rate = keepRate
        mp.videoScale = scaleType
        ensureSession()
        publishSession()
    }

    private fun buildMedia(vlc: LibVLC, item: QueueItem): Media? {
        closeFd()
        val path = item.path ?: mediaStorePath(item.uri)
        if (path != null && File(path).canRead()) return Media(vlc, path)
        val uri = Uri.parse(item.uri)
        return when (uri.scheme) {
            "content" -> {
                val pfd = app.contentResolver.openFileDescriptor(uri, "r") ?: return null
                openFd = pfd
                Media(vlc, pfd.fileDescriptor)
            }
            "file" -> uri.path?.let { Media(vlc, it) }
            null -> Media(vlc, item.uri)
            else -> Media(vlc, uri)
        }
    }

    /** A real file path for media-library links, so VLC can also find subtitle files next to the video. */
    private fun mediaStorePath(uri: String): String? {
        val u = Uri.parse(uri)
        if (u.scheme != "content" || u.authority != MediaStore.AUTHORITY) return null
        return runCatching {
            app.contentResolver.query(u, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun ensureLib(): LibVLC {
        val options = arrayListOf(
            "--audio-time-stretch", // keep voices natural at other speeds
            "--sub-text-scale=${AppSettings.subtitleScale}",
            "--network-caching=1500",
        )
        val key = options.joinToString(" ")
        val existing = libVlc
        if (existing != null && key == libOptionsKey) return existing
        // Options changed (for example subtitle size): start a fresh VLC instance.
        player?.let { p ->
            if (viewsAttached) safeDetach(p)
            viewsAttached = false
            p.setEventListener(null)
            p.release()
        }
        player = null
        existing?.release()
        return LibVLC(app, options).also {
            libVlc = it
            libOptionsKey = key
        }
    }

    private fun ensurePlayer(vlc: LibVLC): MediaPlayer {
        player?.let { if (!it.isReleased) return it }
        return MediaPlayer(vlc).also { p ->
            p.setEventListener(listener)
            player = p
            layout?.let { attachTo(p, it) }
        }
    }

    // ---------------------------------------------------------------- video view

    fun attachView(l: VLCVideoLayout) {
        if (layout === l && viewsAttached) return
        val switching = viewsAttached && layout !== l
        if (viewsAttached) safeDetach(player)
        viewsAttached = false
        layout = l
        player?.let { attachTo(it, l) }
        val open = pendingOpen
        pendingOpen = null
        if (open != null) {
            videoDisabled = false
            open()
            return
        }
        if (videoDisabled || (switching && player?.isPlaying == true)) {
            // Make VLC open a new picture output on the new view.
            if (!videoDisabled) player?.setVideoTrackEnabled(false)
            player?.setVideoTrackEnabled(true)
            videoDisabled = false
        }
    }

    /**
     * libVLC's TextureView code can throw while detaching if Android already destroyed the view's
     * surface (seen when the screen closes after background play). Nothing is left to clean up then.
     */
    private fun safeDetach(p: MediaPlayer?) {
        if (p == null) return
        try {
            p.detachViews()
        } catch (t: Throwable) {
            android.util.Log.w("PlayerEngine", "detachViews failed", t)
        }
    }

    private fun attachTo(p: MediaPlayer, l: VLCVideoLayout) {
        // TextureView so the picture can be pinch-zoomed and panned like the rest of the screen.
        p.attachViews(l, null, true, true)
        viewsAttached = true
        p.videoScale = scaleType
    }

    fun detachView(l: VLCVideoLayout) {
        if (layout !== l) return
        if (viewsAttached) safeDetach(player)
        viewsAttached = false
        layout = null
    }

    /** Audio only: stop decoding the picture while the app is in the background. */
    fun disableVideo() {
        if (!videoDisabled && player != null) {
            player?.setVideoTrackEnabled(false)
            videoDisabled = true
        }
    }

    fun setScaleType(type: MediaPlayer.ScaleType) {
        scaleType = type
        player?.videoScale = type
    }

    val currentScaleType: MediaPlayer.ScaleType get() = scaleType

    // ---------------------------------------------------------------- controls

    val isPlaying: Boolean get() = player?.isPlaying == true

    fun play() {
        val p = player ?: return
        if (_state.value.ended) {
            openCurrent(0L, _state.value.hwDecoding)
            return
        }
        p.play()
    }

    fun pause() {
        player?.pause()
        saveProgress()
    }

    fun togglePlay() {
        if (player?.isPlaying == true) pause() else play()
    }

    fun seekTo(ms: Long, fast: Boolean = false) {
        val p = player ?: return
        val len = _state.value.lengthMs
        val target = if (len > 0) ms.coerceIn(0, len - 200) else ms.coerceAtLeast(0)
        p.setTime(target, fast)
        update { it.copy(timeMs = target, ended = false, resumedFromMs = 0) }
        if (!fast) publishSession()
    }

    fun seekBy(deltaMs: Long) = seekTo(currentTime() + deltaMs)

    fun currentTime(): Long = player?.time?.takeIf { it >= 0 } ?: _state.value.timeMs

    /** The last known position, safe to read from any thread. */
    fun currentTimeSafe(): Long = _state.value.timeMs

    fun setRate(rate: Float) {
        player?.rate = rate
        update { it.copy(rate = rate) }
        publishSession()
    }

    fun next() {
        if (index < queue.lastIndex) {
            saveProgress()
            index++
            openCurrent(null, null)
        }
    }

    fun previous() {
        if (currentTime() > 5_000 || index == 0) {
            seekTo(0)
        } else {
            saveProgress()
            index--
            openCurrent(null, null)
        }
    }

    /** Re-opens the video at the same spot with hardware decoding switched on or off. */
    fun switchDecoder(hw: Boolean) {
        val t = currentTime()
        openCurrent(t, hw)
    }

    fun dismissResumeHint() = update { it.copy(resumedFromMs = 0) }

    // tracks

    fun audioTracks(): List<TrackInfo> = player?.audioTracks.orEmpty().map { TrackInfo(it.id, it.name ?: "Track ${it.id}") }
    fun currentAudioTrack(): Int = player?.audioTrack ?: -1
    fun selectAudioTrack(id: Int) {
        player?.setAudioTrack(id)
        update { it.copy(tracksVersion = it.tracksVersion + 1) }
    }

    fun subtitleTracks(): List<TrackInfo> = player?.spuTracks.orEmpty().map { TrackInfo(it.id, it.name ?: "Track ${it.id}") }
    fun currentSubtitleTrack(): Int = player?.spuTrack ?: -1
    fun selectSubtitleTrack(id: Int) {
        player?.setSpuTrack(id)
        update { it.copy(tracksVersion = it.tracksVersion + 1) }
    }

    /** Loads a subtitle file (.srt, .ass, .vtt, ...) and shows it. */
    fun addSubtitleFile(file: File): Boolean =
        player?.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(file), true) == true

    /** Subtitle delay in milliseconds (VLC counts in microseconds). Positive shows subtitles later. */
    fun subtitleDelayMs(): Long = (player?.spuDelay ?: 0L) / 1000
    fun setSubtitleDelayMs(ms: Long) {
        player?.setSpuDelay(ms * 1000)
    }

    fun audioDelayMs(): Long = (player?.audioDelay ?: 0L) / 1000
    fun setAudioDelayMs(ms: Long) {
        player?.setAudioDelay(ms * 1000)
    }

    /** VLC's own loudness, 100 = normal, up to 200 for a boost. */
    fun setVlcVolume(v: Int) {
        player?.setVolume(v.coerceIn(0, 200))
    }

    fun videoInfo(): List<Pair<String, String>> {
        val p = player ?: return emptyList()
        val out = ArrayList<Pair<String, String>>()
        val media = p.media
        val vt = p.currentVideoTrack
        if (vt != null) {
            out += "Video" to listOfNotNull(vt.codec?.uppercase(), "${vt.width} x ${vt.height}",
                if (vt.frameRateDen > 0) String.format(java.util.Locale.US, "%.2f fps", vt.frameRateNum.toDouble() / vt.frameRateDen) else null
            ).joinToString(" · ")
        }
        if (media != null) {
            for (i in 0 until media.trackCount) {
                val t = media.getTrack(i) ?: continue
                if (t.type == IMedia.Track.Type.Audio) {
                    out += "Audio" to listOfNotNull(t.codec?.uppercase(), t.language, t.description).joinToString(" · ")
                }
            }
            media.release()
        }
        out += "Decoder" to if (_state.value.hwDecoding) "Hardware (with software fallback)" else "Software"
        return out
    }

    // sleep timer

    private val sleepRunnable = Runnable {
        pause()
        update { it.copy(sleepAtElapsedMs = 0) }
        onPlaybackFinished?.invoke()
    }

    fun setSleepTimer(minutes: Int) {
        main.removeCallbacks(sleepRunnable)
        if (minutes <= 0) {
            update { it.copy(sleepAtElapsedMs = 0, sleepAtEnd = false) }
            return
        }
        val at = SystemClock.elapsedRealtime() + minutes * 60_000L
        main.postAtTime(sleepRunnable, SystemClock.uptimeMillis() + minutes * 60_000L)
        update { it.copy(sleepAtElapsedMs = at, sleepAtEnd = false) }
    }

    fun setSleepAtEnd(on: Boolean) {
        main.removeCallbacks(sleepRunnable)
        update { it.copy(sleepAtEnd = on, sleepAtElapsedMs = 0) }
    }

    // ---------------------------------------------------------------- stopping

    /** Stops playback and lets go of the file, keeping VLC ready for the next video. */
    fun stop() {
        trace("stop")
        saveProgress()
        pendingOpen = null
        main.removeCallbacks(sleepRunnable)
        player?.stop()
        closeFd()
        abandonFocus()
        session?.isActive = false
        session?.release()
        session = null
        queue = emptyList()
        index = 0
        _state.value = PlayerState(rate = 1f)
    }

    /** Frees VLC completely (about 30 MB of memory). */
    fun release() {
        trace("release")
        stop()
        player?.let {
            if (viewsAttached) safeDetach(it)
            it.setEventListener(null)
            it.release()
        }
        viewsAttached = false
        player = null
        libVlc?.release()
        libVlc = null
        libOptionsKey = ""
    }

    private fun closeFd() {
        runCatching { openFd?.close() }
        openFd = null
    }

    fun saveProgress() {
        val s = _state.value
        val item = s.item ?: return
        if (s.error != null) return
        if (s.timeMs <= 0 && s.lengthMs <= 0 && !s.ended) return
        val pos = ResumeEntry.positionToSave(s.timeMs, s.lengthMs, s.ended)
        ResumeStore.put(
            item.key,
            ResumeEntry(pos, s.lengthMs, System.currentTimeMillis(), item.title, item.uri, item.path, item.isPrivate),
        )
    }

    // ---------------------------------------------------------------- VLC events

    private val listener = object : MediaPlayer.EventListener {
        override fun onEvent(event: MediaPlayer.Event) {
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    update { it.copy(isPlaying = true, buffering = false, error = null, ended = false) }
                    requestFocus()
                    publishSession()
                }
                MediaPlayer.Event.Paused -> {
                    update { it.copy(isPlaying = false) }
                    publishSession()
                }
                MediaPlayer.Event.Stopped -> update { it.copy(isPlaying = false, buffering = false) }
                MediaPlayer.Event.EndReached -> onEnd()
                MediaPlayer.Event.EncounteredError -> update {
                    it.copy(isPlaying = false, buffering = false, error = "VLC couldn't play this video. The file may be damaged or use a format VLC doesn't know.")
                }
                MediaPlayer.Event.TimeChanged -> {
                    val t = event.timeChanged
                    update { it.copy(timeMs = t) }
                    // Some streams (MPEG-2 in .ts) only learn the picture size after decoding starts.
                    if (!_state.value.hasSize && SystemClock.uptimeMillis() - lastSizeTry > 1000) {
                        lastSizeTry = SystemClock.uptimeMillis()
                        readVideoSize()
                    }
                    if (kotlin.math.abs(t - lastSavedAt) > 5_000) {
                        lastSavedAt = t
                        saveProgress()
                    }
                }
                MediaPlayer.Event.LengthChanged -> {
                    update { it.copy(lengthMs = event.lengthChanged) }
                    publishSession()
                }
                MediaPlayer.Event.Buffering -> update { it.copy(buffering = event.buffering < 100f) }
                MediaPlayer.Event.Vout -> {
                    val n = event.voutCount
                    update { it.copy(voutCount = n, tracksVersion = it.tracksVersion + 1) }
                    readVideoSize()
                }
                MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> {
                    readVideoSize()
                    update { it.copy(tracksVersion = it.tracksVersion + 1) }
                }
            }
        }
    }

    private fun readVideoSize() {
        val p = player ?: return
        var vt: IMedia.VideoTrack? = p.currentVideoTrack
        if (vt == null || vt.width <= 0 || vt.height <= 0) {
            // Fall back to the media's own track list.
            val media = p.media
            if (media != null) {
                for (i in 0 until media.trackCount) {
                    val t = media.getTrack(i)
                    if (t is IMedia.VideoTrack && t.width > 0 && t.height > 0) {
                        vt = t
                        break
                    }
                }
                media.release()
            }
        }
        val track = vt ?: return
        if (track.width <= 0 || track.height <= 0) return
        val rotated = track.orientation == IMedia.VideoTrack.Orientation.LeftBottom ||
            track.orientation == IMedia.VideoTrack.Orientation.RightTop
        val w = PipMath.displayWidth(track.width, track.sarNum, track.sarDen)
        val h = track.height
        update { if (rotated) it.copy(videoWidth = h, videoHeight = w) else it.copy(videoWidth = w, videoHeight = h) }
    }

    private fun onEnd() {
        update { it.copy(ended = true, isPlaying = false, timeMs = it.lengthMs) }
        saveProgress()
        val s = _state.value
        if (s.sleepAtEnd) {
            update { it.copy(sleepAtEnd = false) }
            onPlaybackFinished?.invoke()
            return
        }
        if (AppSettings.autoPlayNext && index < queue.lastIndex) {
            index++
            openCurrent(null, null)
        } else {
            publishSession()
            onPlaybackFinished?.invoke()
        }
    }

    // ---------------------------------------------------------------- audio focus, headphones, media session

    private val audioManager: AudioManager by lazy { app.getSystemService(AudioManager::class.java) }
    private var focusRequest: AudioFocusRequest? = null
    private var pausedByFocusLoss = false
    private var noisyRegistered = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        main.post {
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    pausedByFocusLoss = false
                    pause()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (isPlaying) {
                    pausedByFocusLoss = true
                    pause()
                }
                AudioManager.AUDIOFOCUS_GAIN -> if (pausedByFocusLoss) {
                    pausedByFocusLoss = false
                    play()
                }
            }
        }
    }

    // Headphones unplugged or Bluetooth disconnected: pause instead of playing out loud.
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }

    private fun requestFocus() {
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
            .also { focusRequest = it }
        audioManager.requestAudioFocus(req)
        if (!noisyRegistered) {
            ContextCompat.registerReceiver(
                app, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyRegistered = true
        }
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        if (noisyRegistered) {
            runCatching { app.unregisterReceiver(noisyReceiver) }
            noisyRegistered = false
        }
        pausedByFocusLoss = false
    }

    private var session: MediaSessionCompat? = null

    fun sessionToken(): MediaSessionCompat.Token? = session?.sessionToken

    private fun ensureSession() {
        if (session != null) return
        session = MediaSessionCompat(app, "CinePlayer").also { s ->
            s.setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = play()
                override fun onPause() = pause()
                override fun onSeekTo(pos: Long) = seekTo(pos)
                override fun onSkipToNext() = next()
                override fun onSkipToPrevious() = previous()
                override fun onFastForward() = seekBy(10_000)
                override fun onRewind() = seekBy(-10_000)
                override fun onStop() {
                    stop()
                    onPlaybackFinished?.invoke()
                }
            })
            s.isActive = true
        }
    }

    private fun publishSession() {
        val s = session ?: return
        val st = _state.value
        val item = st.item ?: return
        s.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, if (item.isPrivate) "Private video" else item.title)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, st.lengthMs)
                .build()
        )
        s.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_FAST_FORWARD or PlaybackStateCompat.ACTION_REWIND or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (st.isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    st.timeMs,
                    if (st.isPlaying) st.rate else 0f,
                )
                .build()
        )
    }
}
