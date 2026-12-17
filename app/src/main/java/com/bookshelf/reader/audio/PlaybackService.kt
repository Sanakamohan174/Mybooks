package com.bookshelf.reader.audio

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.bookshelf.reader.MainActivity
import com.bookshelf.reader.data.BookRepository
import com.bookshelf.reader.data.Track
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Plays audiobooks in the background with lock-screen / notification / Bluetooth controls,
 * and saves listening progress every few seconds.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    companion object {
        /** The live player (same process) — used by the sleep timer. */
        @Volatile
        var currentPlayer: ExoPlayer? = null
            private set

        const val EXTRA_OPEN_BOOK = "open_book_id"
    }

    private var session: MediaSession? = null
    private lateinit var repo: BookRepository
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val trackCache = HashMap<Long, List<Track>>()

    private val saver = object : Runnable {
        override fun run() {
            if (currentPlayer?.isPlaying == true) saveProgress()
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        repo = BookRepository.get(this)

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) saveProgress()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                saveProgress()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    player.pauseAtEndOfMediaItems = false
                    SleepTimer.cancel()
                }
            }
        })
        currentPlayer = player

        val openApp = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(
            this, 0, openApp, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(pending)
            .setCallback(object : MediaSession.Callback {
                // Controllers can't send local file URIs directly; rebuild them from request metadata.
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> =
                    Futures.immediateFuture(
                        mediaItems.map { item ->
                            val uri = item.requestMetadata.mediaUri
                            if (uri != null) item.buildUpon().setUri(uri).build() else item
                        }.toMutableList()
                    )
            })
            .build()

        handler.post(saver)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        saveProgress()
        handler.removeCallbacks(saver)
        session?.run {
            player.release()
            release()
        }
        session = null
        currentPlayer = null
        scope.cancel()
        super.onDestroy()
    }

    private fun saveProgress() {
        val p = currentPlayer ?: return
        val item = p.currentMediaItem ?: return
        val bookId = item.mediaId.substringBefore(':').toLongOrNull() ?: return
        val index = p.currentMediaItemIndex
        val pos = p.currentPosition.coerceAtLeast(0)
        val cached = trackCache[bookId]
        if (cached != null) {
            persist(bookId, cached, index, pos)
        } else {
            scope.launch {
                val tracks = repo.getTracks(bookId)
                trackCache[bookId] = tracks
                persist(bookId, tracks, index, pos)
            }
        }
    }

    private fun persist(bookId: Long, tracks: List<Track>, index: Int, pos: Long) {
        val total = tracks.sumOf { it.durationMs }.coerceAtLeast(1)
        val before = tracks.take(index).sumOf { it.durationMs }
        val progress = ((before + pos).toFloat() / total).coerceIn(0f, 1f)
        repo.saveProgressAsync(bookId, progress, "$index:$pos")
    }
}

/** Pauses playback after a delay, or at the end of the current track. */
object SleepTimer {
    private val handler = Handler(Looper.getMainLooper())

    /** Wall-clock time when playback will pause, or 0 when off. */
    var endsAt by mutableLongStateOf(0L)
        private set
    var endOfTrack by mutableStateOf(false)
        private set

    private val pauseRunnable = Runnable {
        PlaybackService.currentPlayer?.pause()
        endsAt = 0L
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun start(minutes: Int) {
        cancel()
        endsAt = System.currentTimeMillis() + minutes * 60_000L
        handler.postDelayed(pauseRunnable, minutes * 60_000L)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun startEndOfTrack() {
        cancel()
        endOfTrack = true
        PlaybackService.currentPlayer?.pauseAtEndOfMediaItems = true
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun cancel() {
        handler.removeCallbacks(pauseRunnable)
        if (endOfTrack) PlaybackService.currentPlayer?.pauseAtEndOfMediaItems = false
        endsAt = 0L
        endOfTrack = false
    }
}
