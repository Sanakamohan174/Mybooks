package com.bookshelf.videoplayer.ui

import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bookshelf.videoplayer.PlayerActivity
import com.bookshelf.videoplayer.core.GestureMath
import com.bookshelf.videoplayer.core.TimeFormat
import com.bookshelf.videoplayer.data.AppSettings
import com.bookshelf.videoplayer.player.PlayerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.videolan.libvlc.MediaPlayer

enum class HudKind { SEEK_FORWARD, SEEK_BACK, BRIGHTNESS, VOLUME, ZOOM, SPEED, INFO, PLAY, PAUSE }

data class Hud(val kind: HudKind, val text: String, val level: Float? = null)

enum class Panel { NONE, AUDIO, SUBTITLES, SPEED, MORE, ASPECT, SLEEP, INFO }

/** The screen-side state and gesture logic of the player (what is shown, brightness, volume, zoom). */
class PlayerUi(private val activity: PlayerActivity, private val scope: CoroutineScope) {

    var controlsVisible by mutableStateOf(true)
    var locked by mutableStateOf(false)
    var lockHintVisible by mutableStateOf(false)
    var hud by mutableStateOf<Hud?>(null)
    var panel by mutableStateOf(Panel.NONE)
    var zoom by mutableFloatStateOf(1f)
    var panX by mutableFloatStateOf(0f)
    var panY by mutableFloatStateOf(0f)
    var showRemaining by mutableStateOf(false)

    /** Bumped on every touch so the controls stay up while you use them. */
    var interaction by mutableIntStateOf(0)
        private set

    private val audio = activity.getSystemService(AudioManager::class.java)
    private val maxVolumeIndex = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    private var volumeLevel = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolumeIndex
    private var brightness = initialBrightness()

    private var hudJob: Job? = null
    private var lockHintJob: Job? = null
    private var singleTapJob: Job? = null
    private var lastTapAt = 0L
    private var tapStreakZone = 0
    private var tapStreakUntil = 0L
    private var tapStreakTotalMs = 0L

    private var seekStartMs = 0L
    private var seekTargetMs = -1L
    private var lastLiveSeekAt = 0L
    private var rateBeforeHold = 1f

    fun touched() {
        interaction++
    }

    private fun initialBrightness(): Float {
        val w = activity.window.attributes.screenBrightness
        if (w > 0f) return w
        val sys = runCatching {
            Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128)
        return (sys / 255f).coerceIn(0.05f, 1f)
    }

    fun showHud(h: Hud, holdMs: Long = 900) {
        hudJob?.cancel()
        hud = h
        hudJob = scope.launch {
            delay(holdMs)
            hud = null
        }
    }

    private fun keepHud(h: Hud) {
        hudJob?.cancel()
        hud = h
    }

    // ------------------------------------------------------------ taps

    fun onTap(fractionX: Float) {
        touched()
        if (panel != Panel.NONE) {
            panel = Panel.NONE
            return
        }
        if (locked) {
            showLockHint()
            return
        }
        val now = SystemClock.uptimeMillis()
        val zone = GestureMath.tapZone(fractionX)
        val streaking = zone != 0 && zone == tapStreakZone && now < tapStreakUntil
        val isDouble = now - lastTapAt < DOUBLE_TAP_MS && singleTapJob?.isActive == true
        android.util.Log.d("CineGesture", "tap zone=$zone double=$isDouble streak=$streaking gap=${now - lastTapAt}")
        lastTapAt = now
        if (streaking || isDouble) {
            singleTapJob?.cancel()
            doubleTap(zone, continuing = streaking)
            return
        }
        singleTapJob = scope.launch {
            delay(DOUBLE_TAP_MS)
            controlsVisible = !controlsVisible
        }
    }

    private fun doubleTap(zone: Int, continuing: Boolean) {
        val s = PlayerEngine.state.value
        if (zone == 0) {
            PlayerEngine.togglePlay()
            showHud(Hud(if (s.isPlaying) HudKind.PAUSE else HudKind.PLAY, if (s.isPlaying) "Paused" else "Playing"))
            return
        }
        if (s.lengthMs <= 0) return
        val step = AppSettings.doubleTapSeconds * 1000L * zone
        tapStreakTotalMs = if (continuing) tapStreakTotalMs + step else step
        tapStreakZone = zone
        tapStreakUntil = SystemClock.uptimeMillis() + STREAK_MS
        PlayerEngine.seekBy(step)
        val secs = kotlin.math.abs(tapStreakTotalMs) / 1000
        showHud(Hud(if (zone > 0) HudKind.SEEK_FORWARD else HudKind.SEEK_BACK, (if (zone > 0) "+" else "-") + "$secs s"), 700)
    }

    private fun showLockHint() {
        lockHintJob?.cancel()
        lockHintVisible = true
        lockHintJob = scope.launch {
            delay(2500)
            lockHintVisible = false
        }
    }

    fun toggleLock() {
        locked = !locked
        if (locked) {
            controlsVisible = false
            panel = Panel.NONE
            showLockHint()
            showHud(Hud(HudKind.INFO, "Screen locked"))
        } else {
            lockHintVisible = false
            controlsVisible = true
            showHud(Hud(HudKind.INFO, "Screen unlocked"))
        }
    }

    // ------------------------------------------------------------ long press: 2x while held

    fun onHoldStart() {
        if (locked) return
        val s = PlayerEngine.state.value
        if (!s.isPlaying) return
        rateBeforeHold = s.rate
        PlayerEngine.setRate(if (s.rate >= 2f) s.rate else 2f)
        keepHud(Hud(HudKind.SPEED, "2x speed"))
    }

    fun onHoldEnd() {
        if (hud?.kind == HudKind.SPEED) {
            PlayerEngine.setRate(rateBeforeHold)
            hud = null
        }
    }

    // ------------------------------------------------------------ swipes

    fun onSeekStart() {
        seekStartMs = PlayerEngine.currentTime()
        seekTargetMs = -1
    }

    fun onSeekDrag(fractionOfWidth: Float) {
        val s = PlayerEngine.state.value
        if (s.lengthMs <= 0) return
        val target = GestureMath.seekTarget(seekStartMs, s.lengthMs, fractionOfWidth)
        seekTargetMs = target
        val diff = target - seekStartMs
        keepHud(
            Hud(
                if (diff >= 0) HudKind.SEEK_FORWARD else HudKind.SEEK_BACK,
                "${TimeFormat.clock(target)}   ${TimeFormat.signed(diff)}",
                target.toFloat() / s.lengthMs,
            )
        )
        val now = SystemClock.uptimeMillis()
        if (now - lastLiveSeekAt > 150) {
            lastLiveSeekAt = now
            PlayerEngine.seekTo(target, fast = true)
        }
    }

    fun onSeekEnd() {
        if (seekTargetMs >= 0) PlayerEngine.seekTo(seekTargetMs)
        seekTargetMs = -1
        showHud(hud ?: return, 500)
    }

    fun onBrightnessDrag(fractionUp: Float) {
        brightness = GestureMath.brightness(brightness, fractionUp)
        activity.window.attributes = activity.window.attributes.apply { screenBrightness = brightness }
        keepHud(Hud(HudKind.BRIGHTNESS, "Brightness ${(brightness * 100).toInt()}%", brightness))
    }

    fun onVolumeDrag(fractionUp: Float) {
        setVolume(GestureMath.volume(volumeLevel, fractionUp, maxBoost()))
    }

    /** The phone's volume may have been changed elsewhere (notification shade, other apps) since we last looked. */
    fun syncVolume() {
        if (volumeLevel > 1.001f) return // boosted: the phone is at max, keep our boost
        volumeLevel = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolumeIndex
    }

    fun onVolumeKey(up: Boolean) {
        touched()
        syncVolume()
        val step = if (volumeLevel >= 1f && (up || volumeLevel > 1.001f)) 0.1f else 1f / maxVolumeIndex
        setVolume(GestureMath.volume(volumeLevel, if (up) step else -step, maxBoost()))
        showHud(hud ?: return, 900)
    }

    private fun maxBoost() = if (AppSettings.volumeBoost) 2f else 1f

    private fun setVolume(level: Float) {
        volumeLevel = level
        runCatching {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, GestureMath.systemVolumeIndex(level, maxVolumeIndex), 0)
        }
        PlayerEngine.setVlcVolume(GestureMath.vlcVolume(level))
        keepHud(Hud(HudKind.VOLUME, GestureMath.volumeLabel(level, maxVolumeIndex), level / maxBoost()))
    }

    fun onGestureEnd() {
        if (hud?.kind in setOf(HudKind.BRIGHTNESS, HudKind.VOLUME, HudKind.ZOOM)) showHud(hud!!, 600)
    }

    // ------------------------------------------------------------ pinch zoom

    fun onZoom(change: Float, dx: Float, dy: Float, width: Float, height: Float) {
        zoom = GestureMath.zoom(zoom, change)
        val (x, y) = GestureMath.clampPan(panX + dx, panY + dy, zoom, width, height)
        panX = x
        panY = y
        keepHud(Hud(HudKind.ZOOM, "Zoom ${(zoom * 100).toInt()}%"))
    }

    fun onZoomEnd() {
        zoom = GestureMath.snapZoom(zoom)
        if (zoom <= 1f) {
            panX = 0f
            panY = 0f
        }
        showHud(Hud(HudKind.ZOOM, "Zoom ${(zoom * 100).toInt()}%"), 600)
    }

    fun resetZoom() {
        zoom = 1f
        panX = 0f
        panY = 0f
    }

    // ------------------------------------------------------------ aspect ratio

    fun cycleAspect() {
        val order = ASPECTS.map { it.first }
        val i = order.indexOf(PlayerEngine.currentScaleType)
        val next = order[(i + 1) % order.size]
        setAspect(next)
    }

    fun setAspect(type: MediaPlayer.ScaleType) {
        resetZoom()
        PlayerEngine.setScaleType(type)
        showHud(Hud(HudKind.INFO, ASPECTS.firstOrNull { it.first == type }?.second ?: "Fit"))
    }

    companion object {
        const val DOUBLE_TAP_MS = 300L // Android's standard double-tap window
        const val STREAK_MS = 700L

        val ASPECTS = listOf(
            MediaPlayer.ScaleType.SURFACE_BEST_FIT to "Fit to screen",
            MediaPlayer.ScaleType.SURFACE_FIT_SCREEN to "Crop to fill",
            MediaPlayer.ScaleType.SURFACE_FILL to "Stretch",
            MediaPlayer.ScaleType.SURFACE_16_9 to "16:9",
            MediaPlayer.ScaleType.SURFACE_4_3 to "4:3",
            MediaPlayer.ScaleType.SURFACE_235_1 to "2.35:1",
            MediaPlayer.ScaleType.SURFACE_ORIGINAL to "Original size",
        )
    }
}
