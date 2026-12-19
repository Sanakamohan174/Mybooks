package com.bookshelf.videoplayer

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bookshelf.videoplayer.core.PipMath
import com.bookshelf.videoplayer.data.AppSettings
import com.bookshelf.videoplayer.data.LeaveMode
import com.bookshelf.videoplayer.player.PlaybackService
import com.bookshelf.videoplayer.player.PlayerEngine
import com.bookshelf.videoplayer.player.PlayerState
import com.bookshelf.videoplayer.player.QueueItem
import com.bookshelf.videoplayer.ui.PlayerScreen
import com.bookshelf.videoplayer.ui.theme.CineTheme
import kotlinx.coroutines.launch
import java.io.File

class PlayerActivity : ComponentActivity() {

    companion object {
        const val ACTION_RESUME_UI = "com.bookshelf.videoplayer.RESUME_UI"
        private const val EXTRA_FROM_QUEUE = "from_queue"
        private const val ACTION_PIP = "com.bookshelf.videoplayer.PIP_CONTROL"
        private const val PIP_BACK = 1
        private const val PIP_TOGGLE = 2
        private const val PIP_FORWARD = 3

        /** The newest player screen. An older one that is still closing must not pause or free the engine. */
        private var current: PlayerActivity? = null

        // The list to play is handed over in memory: a folder can hold hundreds of videos.
        private var pendingQueue: List<QueueItem>? = null
        private var pendingIndex = 0

        fun launch(context: Context, items: List<QueueItem>, index: Int) {
            pendingQueue = items
            pendingIndex = index
            context.startActivity(Intent(context, PlayerActivity::class.java).putExtra(EXTRA_FROM_QUEUE, true))
        }
    }

    val inPip = mutableStateOf(false)

    /** Set by the player screen so volume keys move the same volume (and boost) as the swipe. */
    var volumeKeyHandler: ((up: Boolean) -> Unit)? = null

    private var lastPipKey: List<Any>? = null
    private var orientedForOpen = -1
    private var secureOn = false
    private var keepOnOn = false

    private val pickSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadSubtitle(uri)
    }

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.getIntExtra("cmd", 0)) {
                PIP_BACK -> PlayerEngine.seekBy(-10_000)
                PIP_TOGGLE -> PlayerEngine.togglePlay()
                PIP_FORWARD -> PlayerEngine.seekBy(10_000)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlayerEngine.init(this)
        current = this
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        hideSystemBars()
        if (AppSettings.rememberBrightness && AppSettings.savedBrightness > 0f) {
            window.attributes = window.attributes.apply { screenBrightness = AppSettings.savedBrightness }
        }
        PlayerEngine.onPlaybackFinished = { finishPlayer() }
        ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(ACTION_PIP), ContextCompat.RECEIVER_NOT_EXPORTED)

        val restoring = savedInstanceState != null && PlayerEngine.hasMedia
        if (!restoring) handleIntent(intent)

        setContent {
            CineTheme(dark = true) {
                PlayerScreen(this, inPip.value)
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                PlayerEngine.state.collect { applyState(it) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        current = this
        PlayerEngine.onPlaybackFinished = { finishPlayer() }
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val queue = pendingQueue
        when {
            intent.action == ACTION_RESUME_UI -> if (!PlayerEngine.hasMedia) finish()
            intent.getBooleanExtra(EXTRA_FROM_QUEUE, false) && queue != null -> {
                pendingQueue = null
                PlayerEngine.playQueue(this, queue, pendingIndex, waitForSurface = true)
            }
            intent.data != null -> {
                val uri = intent.data!!
                val item = QueueItem(
                    uri = uri.toString(),
                    path = if (uri.scheme == "file") uri.path else null,
                    title = displayName(uri),
                )
                PlayerEngine.playQueue(this, listOf(item), 0, waitForSurface = true)
            }
            !PlayerEngine.hasMedia -> finish()
        }
    }

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "content") {
            runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.let { return it }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: uri.toString()
    }

    private fun applyState(s: PlayerState) {
        val private = s.item?.isPrivate == true
        if (private != secureOn) {
            secureOn = private
            if (private) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (s.isPlaying != keepOnOn) {
            keepOnOn = s.isPlaying
            if (s.isPlaying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        // Turn the screen to match the video, once per video, like MX Player's auto rotation.
        if (s.hasSize && orientedForOpen != s.openCount && !inPip.value) {
            orientedForOpen = s.openCount
            requestedOrientation = if (PipMath.isLandscape(s.videoWidth, s.videoHeight))
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        updatePipParams(s)
    }

    /** Cycles Landscape -> Portrait -> Auto-rotate and returns the name of the new mode. */
    fun cycleOrientation(): String {
        val next = when (requestedOrientation) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        requestedOrientation = next
        return when (next) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE -> "Landscape"
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT -> "Portrait"
            else -> "Auto-rotate"
        }
    }

    fun pickSubtitleFile() {
        pickSubtitle.launch(arrayOf("*/*"))
    }

    private fun loadSubtitle(uri: Uri) {
        lifecycleScope.launch {
            val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val name = displayName(uri).replace('/', '_')
                    val dir = File(cacheDir, "subtitles").apply { mkdirs() }
                    val out = File(dir, name)
                    contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
                    out
                }.getOrNull()
            }
            if (file == null || !PlayerEngine.addSubtitleFile(file)) {
                android.widget.Toast.makeText(this@PlayerActivity, "Couldn't load that subtitle file", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---------------------------------------------------------------- picture-in-picture

    private val pipSupported: Boolean
        get() = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun pipParams(s: PlayerState): PictureInPictureParams {
        val (w, h) = PipMath.aspect(s.videoWidth, s.videoHeight)
        fun action(icon: Int, title: String, cmd: Int) = RemoteAction(
            Icon.createWithResource(this, icon), title, title,
            PendingIntent.getBroadcast(
                this, cmd, Intent(ACTION_PIP).setPackage(packageName).putExtra("cmd", cmd),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(w, h))
            .setActions(
                listOf(
                    action(R.drawable.ic_replay, "Back 10 seconds", PIP_BACK),
                    if (s.isPlaying) action(R.drawable.ic_pause, "Pause", PIP_TOGGLE) else action(R.drawable.ic_play, "Play", PIP_TOGGLE),
                    action(R.drawable.ic_forward, "Forward 10 seconds", PIP_FORWARD),
                )
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(AppSettings.leaveMode == LeaveMode.PIP && s.isPlaying && s.hasVideo)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePipParams(s: PlayerState) {
        if (!pipSupported) return
        val key = listOf(s.isPlaying, s.videoWidth, s.videoHeight, s.voutCount, AppSettings.leaveMode)
        if (key == lastPipKey) return
        lastPipKey = key
        runCatching { setPictureInPictureParams(pipParams(s)) }
    }

    fun enterPip(): Boolean {
        if (!pipSupported) return false
        val s = PlayerEngine.state.value
        return runCatching { enterPictureInPictureMode(pipParams(s)) }.getOrDefault(false)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val s = PlayerEngine.state.value
        // Android 12+ can enter on its own (auto-enter), but asking here also covers a leave mode changed mid-video.
        if (AppSettings.leaveMode == LeaveMode.PIP && s.isPlaying && s.hasVideo && !isInPictureInPictureMode) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED && current === this) {
            // The picture-in-picture window was swiped away: stop, like closing the player.
            PlayerEngine.stop()
            finishAndRemoveTask()
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onResume() {
        super.onResume()
        current = this
        lastPipKey = null
        updatePipParams(PlayerEngine.state.value)
        if (PlaybackService.running) PlaybackService.stop(this)
        if (!PlayerEngine.hasMedia && intent?.action == ACTION_RESUME_UI) finish()
    }

    override fun onPause() {
        super.onPause()
        if (current === this && !isFinishing && !isChangingConfigurations && !isInPictureInPictureMode &&
            AppSettings.leaveMode == LeaveMode.BACKGROUND && PlayerEngine.isPlaying
        ) {
            // Started while the screen is still visible: Android allows that, and keeps it going after.
            PlaybackService.start(this)
        }
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations || isFinishing || current !== this) return
        if (PlaybackService.running) PlayerEngine.disableVideo() else PlayerEngine.pause()
    }

    override fun onDestroy() {
        unregisterReceiver(pipReceiver)
        if (current === this) {
            if (isFinishing) {
                if (AppSettings.rememberBrightness) {
                    val b = window.attributes.screenBrightness
                    if (b > 0f) AppSettings.savedBrightness = b
                }
                if (!PlaybackService.running) PlayerEngine.release()
                PlayerEngine.onPlaybackFinished = null
            }
            current = null
        }
        super.onDestroy()
    }

    private fun finishPlayer() {
        PlaybackService.stop(this)
        if (!isFinishing) finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val handler = volumeKeyHandler
        if (handler != null && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            handler(keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                PlayerEngine.togglePlay(); return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                PlayerEngine.seekBy(-10_000); return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                PlayerEngine.seekBy(10_000); return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
