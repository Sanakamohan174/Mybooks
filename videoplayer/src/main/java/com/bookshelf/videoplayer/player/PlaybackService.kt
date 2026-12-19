package com.bookshelf.videoplayer.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.bookshelf.videoplayer.PlayerActivity
import com.bookshelf.videoplayer.R
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps audio playing with a notification while the app is in the background. */
class PlaybackService : Service() {

    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 7
        const val ACTION_TOGGLE = "com.bookshelf.videoplayer.TOGGLE"
        const val ACTION_STOP = "com.bookshelf.videoplayer.STOP"

        @Volatile
        var running = false
            private set

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }

    private val scope = MainScope()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Playing in the background", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        scope.launch {
            PlayerEngine.state
                .map { Triple(it.item, it.isPlaying, it.ended) }
                .distinctUntilChanged()
                .collect { (item, _, _) ->
                    if (item == null) stopSelf() else nm.notify(NOTIFICATION_ID, build())
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> PlayerEngine.togglePlay()
            ACTION_STOP -> {
                PlayerEngine.stop()
                PlayerEngine.onPlaybackFinished?.invoke()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        PlayerEngine.stop()
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun build(): Notification {
        val s = PlayerEngine.state.value
        val item = s.item
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, PlayerActivity::class.java).setAction(PlayerActivity.ACTION_RESUME_UI)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(a: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, PlaybackService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE,
        )
        val private = item?.isPrivate == true
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(if (private) "Private video" else item?.title ?: "Cine Player")
            .setContentText(if (s.isPlaying) "Playing in the background" else "Paused")
            .setContentIntent(open)
            .setOngoing(s.isPlaying)
            .setSilent(true)
            .setVisibility(if (private) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(
                if (s.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                if (s.isPlaying) "Pause" else "Play",
                action(ACTION_TOGGLE, 1),
            )
            .addAction(R.drawable.ic_close, "Close", action(ACTION_STOP, 2))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(PlayerEngine.sessionToken())
                    .setShowActionsInCompactView(0, 1)
            )
            .build()
    }
}
