@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.bookshelf.videoplayer.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookshelf.videoplayer.PlayerActivity
import com.bookshelf.videoplayer.core.Library
import com.bookshelf.videoplayer.core.TimeFormat
import com.bookshelf.videoplayer.data.AppSettings
import com.bookshelf.videoplayer.data.LeaveMode
import com.bookshelf.videoplayer.player.PlayerEngine
import com.bookshelf.videoplayer.player.PlayerState
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs

private val PanelBg = Color(0xF0121419)
private val Scrim = Color(0x99000000)

@Composable
fun PlayerScreen(activity: PlayerActivity, inPip: Boolean) {
    val s by PlayerEngine.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val ui = remember { PlayerUi(activity, scope) }

    DisposableEffect(ui) {
        activity.volumeKeyHandler = { up -> ui.onVolumeKey(up) }
        onDispose { activity.volumeKeyHandler = null }
    }

    // Hide the controls a few seconds after the last touch while the video plays.
    LaunchedEffect(ui.controlsVisible, s.isPlaying, ui.interaction, ui.panel) {
        if (ui.controlsVisible && s.isPlaying && ui.panel == Panel.NONE) {
            delay(3500)
            ui.controlsVisible = false
        }
    }

    BackHandler(enabled = ui.locked || ui.panel != Panel.NONE) {
        if (ui.panel != Panel.NONE) ui.panel = Panel.NONE else ui.onTap(0.5f)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VlcVideoView(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = ui.zoom
                    scaleY = ui.zoom
                    translationX = ui.panX
                    translationY = ui.panY
                }
        )
        if (inPip) return@Box

        GestureLayer(ui)

        if (s.error == null && s.item != null && (s.buffering || (!s.isPlaying && s.timeMs <= 0L && !s.ended && s.lengthMs <= 0L))) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(48.dp), color = Color.White)
        }

        HudView(ui.hud, Modifier.align(Alignment.TopCenter).padding(top = 72.dp))

        AnimatedVisibility(
            visible = ui.controlsVisible && !ui.locked && ui.panel == Panel.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Controls(activity, ui, s)
        }

        if (ui.locked && ui.lockHintVisible) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                IconButton(
                    onClick = { ui.toggleLock() },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(16.dp)
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Scrim),
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = "Unlock screen", tint = Color.White)
                }
            }
        }

        if (s.resumedFromMs > 0 && !ui.locked) ResumeChip(s, Modifier.align(Alignment.BottomStart))

        if (ui.panel != Panel.NONE) Panels(activity, ui, s)

        s.error?.let { ErrorView(activity, it, s) }
    }
}

// ---------------------------------------------------------------- gestures

@Composable
private fun GestureLayer(ui: PlayerUi) {
    val density = LocalDensity.current
    val edgePx = with(density) { 40.dp.toPx() }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(ui) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    ui.touched()
                    ui.syncVolume()
                    // 0 none, 1 seek, 2 brightness, 3 volume, 4 zoom, 5 hold, -1 ignored (system edge swipe)
                    var mode = if (down.position.y < edgePx || down.position.y > h - edgePx) -1 else 0
                    var dx = 0f
                    var dy = 0f
                    var moved = false
                    while (true) {
                        val event: PointerEvent? = if (mode == 0 && !moved) {
                            withTimeoutOrNull(450L) { awaitPointerEvent() }
                        } else {
                            awaitPointerEvent()
                        }
                        if (event == null) {
                            // Finger held still: play at 2x until it lifts (MX Player style).
                            mode = 5
                            ui.onHoldStart()
                            continue
                        }
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break
                        if (ui.locked) {
                            val c = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
                            if (abs(c.position.x - down.position.x) > slop || abs(c.position.y - down.position.y) > slop) moved = true
                            continue
                        }
                        if (pressed >= 2 && (mode == 0 || mode == 4 || mode == -1)) {
                            mode = 4
                            moved = true
                            val pan = event.calculatePan()
                            ui.onZoom(event.calculateZoom(), pan.x, pan.y, w, h)
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        if (mode == 4 || mode == 5) continue
                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
                        val d = change.positionChange()
                        dx += d.x
                        dy += d.y
                        if (mode == -1) {
                            if (abs(dx) > slop || abs(dy) > slop) moved = true
                            continue
                        }
                        if (mode == 0 && (abs(dx) > slop || abs(dy) > slop)) {
                            moved = true
                            mode = if (abs(dx) > abs(dy)) 1 else if (down.position.x < w / 2) 2 else 3
                            if (mode == 1) ui.onSeekStart()
                        }
                        when (mode) {
                            1 -> ui.onSeekDrag(dx / w)
                            2 -> ui.onBrightnessDrag(-d.y / h)
                            3 -> ui.onVolumeDrag(-d.y / h)
                        }
                        if (mode > 0) change.consume()
                    }
                    android.util.Log.d("CineGesture", "gesture end mode=$mode moved=$moved at=${down.position}")
                    when (mode) {
                        1 -> ui.onSeekEnd()
                        4 -> ui.onZoomEnd()
                        5 -> ui.onHoldEnd()
                        2, 3 -> ui.onGestureEnd()
                        else -> if (!moved) ui.onTap(down.position.x / w)
                    }
                }
            }
    )
}

// ---------------------------------------------------------------- controls

@Composable
private fun Controls(activity: PlayerActivity, ui: PlayerUi, s: PlayerState) {
    Box(Modifier.fillMaxSize()) {
        // top bar
        Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { activity.finish() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                s.item?.title ?: "",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TopIcon(Icons.Filled.Audiotrack, "Audio track") { ui.panel = Panel.AUDIO }
            TopIcon(Icons.Filled.ClosedCaption, "Subtitles") { ui.panel = Panel.SUBTITLES }
            TopIcon(Icons.Filled.Speed, "Playback speed") { ui.panel = Panel.SPEED }
            TopIcon(Icons.Filled.MoreVert, "More") { ui.panel = Panel.MORE }
        }

        // center: previous, play/pause, next
        Row(
            Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(36.dp),
        ) {
            RoundButton(Icons.Filled.SkipPrevious, "Previous", 52.dp, enabled = true) { ui.touched(); PlayerEngine.previous() }
            RoundButton(
                if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                if (s.isPlaying) "Pause" else "Play",
                72.dp,
                enabled = true,
            ) { ui.touched(); PlayerEngine.togglePlay() }
            RoundButton(Icons.Filled.SkipNext, "Next", 52.dp, enabled = s.hasNext) { ui.touched(); PlayerEngine.next() }
        }

        // bottom: seek bar and tools
        Column(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            SeekBar(ui, s)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TopIcon(Icons.Filled.Lock, "Lock screen") { ui.toggleLock() }
                TopIcon(Icons.Filled.AspectRatio, "Aspect ratio") { ui.touched(); ui.cycleAspect() }
                TopIcon(Icons.Filled.ScreenRotation, "Rotate") {
                    ui.touched()
                    ui.showHud(Hud(HudKind.INFO, activity.cycleOrientation()))
                }
                Spacer(Modifier.weight(1f))
                if (s.rate != 1f) {
                    Text(
                        "${formatRate(s.rate)}x",
                        color = Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x553D8BFF))
                            .clickable { ui.panel = Panel.SPEED }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    if (s.hwDecoding) "HW" else "SW",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            ui.touched()
                            PlayerEngine.switchDecoder(!s.hwDecoding)
                            ui.showHud(Hud(HudKind.INFO, if (s.hwDecoding) "Software decoder" else "Hardware decoder"))
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
                TopIcon(Icons.Filled.PictureInPictureAlt, "Picture in picture") { activity.enterPip() }
            }
        }
    }
}

@Composable
private fun SeekBar(ui: PlayerUi, s: PlayerState) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val len = s.lengthMs
    val shown = if (dragging) (dragValue * len).toLong() else s.timeMs
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(TimeFormat.clock(shown), color = Color.White, fontSize = 13.sp, modifier = Modifier.widthIn(min = 52.dp))
        Slider(
            value = if (dragging) dragValue else if (len > 0) (s.timeMs.toFloat() / len).coerceIn(0f, 1f) else 0f,
            onValueChange = {
                ui.touched()
                dragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                if (len > 0) PlayerEngine.seekTo((dragValue * len).toLong())
                dragging = false
            },
            enabled = len > 0,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = Color(0x55FFFFFF),
            ),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Text(
            if (ui.showRemaining && len > 0) "-" + TimeFormat.clock(len - shown) else TimeFormat.clock(len),
            color = Color.White,
            fontSize = 13.sp,
            modifier = Modifier.widthIn(min = 52.dp).clickable { ui.showRemaining = !ui.showRemaining },
        )
    }
}

@Composable
private fun TopIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, contentDescription = label, tint = Color.White) }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, size: androidx.compose.ui.unit.Dp, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(size).clip(CircleShape).background(Scrim),
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) Color.White else Color(0x66FFFFFF), modifier = Modifier.size(size * 0.55f))
    }
}

private fun formatRate(r: Float): String =
    if (r == r.toInt().toFloat()) r.toInt().toString() else String.format(java.util.Locale.US, "%.2f", r).trimEnd('0').trimEnd('.')

// ---------------------------------------------------------------- overlays

@Composable
private fun HudView(hud: Hud?, modifier: Modifier) {
    if (hud == null) return
    val icon = when (hud.kind) {
        HudKind.SEEK_FORWARD -> Icons.Filled.FastForward
        HudKind.SEEK_BACK -> Icons.Filled.FastRewind
        HudKind.BRIGHTNESS -> Icons.Filled.BrightnessMedium
        HudKind.VOLUME -> Icons.Filled.VolumeUp
        HudKind.ZOOM -> Icons.Filled.ZoomIn
        HudKind.SPEED -> Icons.Filled.Speed
        HudKind.PLAY -> Icons.Filled.PlayArrow
        HudKind.PAUSE -> Icons.Filled.Pause
        HudKind.INFO -> Icons.Filled.Info
    }
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Scrim)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(hud.text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
        hud.level?.let {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { it.coerceIn(0f, 1f) },
                modifier = Modifier.width(160.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color(0x55FFFFFF),
            )
        }
    }
}

@Composable
private fun ResumeChip(s: PlayerState, modifier: Modifier) {
    LaunchedEffect(s.openCount) {
        delay(6000)
        PlayerEngine.dismissResumeHint()
    }
    Row(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(start = 16.dp, bottom = 110.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(PanelBg)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Resumed from ${TimeFormat.clock(s.resumedFromMs)}", color = Color.White, fontSize = 14.sp)
        TextButton(onClick = { PlayerEngine.seekTo(0) }) { Text("Start over") }
    }
}

@Composable
private fun ErrorView(activity: PlayerActivity, message: String, s: PlayerState) {
    Column(
        Modifier.fillMaxSize().background(Color(0xE6000000)).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text(message, color = Color.White, fontSize = 16.sp)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { activity.finish() }) { Text("Close") }
            if (s.hasNext) OutlinedButton(onClick = { PlayerEngine.next() }) { Text("Next video") }
        }
    }
}

// ---------------------------------------------------------------- side panels

@Composable
private fun Panels(activity: PlayerActivity, ui: PlayerUi, s: PlayerState) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val close = { ui.panel = Panel.NONE }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x40000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() }
    ) {
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .fillMaxWidth(if (landscape) 0.42f else 0.86f)
                .background(PanelBg)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            when (ui.panel) {
                Panel.AUDIO -> AudioPanel(s, close)
                Panel.SUBTITLES -> SubtitlePanel(activity, s, close)
                Panel.SPEED -> SpeedPanel(s, close)
                Panel.MORE -> MorePanel(ui, s, close)
                Panel.ASPECT -> AspectPanel(ui, close)
                Panel.SLEEP -> SleepPanel(s, close)
                Panel.INFO -> InfoPanel(s, close)
                Panel.NONE -> Unit
            }
        }
    }
}

@Composable
private fun PanelTitle(title: String, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
    }
    HorizontalDivider(color = Color(0x22FFFFFF))
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color(0xCCFFFFFF), modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
        }
        Text(label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (selected) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun DelayRow(label: String, valueMs: Long, step: Long, onChange: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = { onChange(valueMs - step) }) { Text("-", fontSize = 20.sp) }
        Text(
            String.format(java.util.Locale.US, "%+.2f s", valueMs / 1000.0),
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier.clickable { onChange(0) },
        )
        TextButton(onClick = { onChange(valueMs + step) }) { Text("+", fontSize = 20.sp) }
    }
}

@Composable
private fun AudioPanel(s: PlayerState, close: () -> Unit) {
    PanelTitle("Audio", close)
    val tracks = remember(s.tracksVersion) { PlayerEngine.audioTracks() }
    var current by remember(s.tracksVersion) { mutableStateOf(PlayerEngine.currentAudioTrack()) }
    if (tracks.isEmpty()) Text("No audio tracks", color = Color(0x99FFFFFF), modifier = Modifier.padding(8.dp))
    tracks.forEach { t ->
        ChoiceRow(t.name, t.id == current, Icons.Filled.Headphones) {
            PlayerEngine.selectAudioTrack(t.id)
            current = t.id
        }
    }
    Spacer(Modifier.height(8.dp))
    var delayMs by remember { mutableLongStateOf(PlayerEngine.audioDelayMs()) }
    DelayRow("Audio delay", delayMs, 50) {
        delayMs = it
        PlayerEngine.setAudioDelayMs(it)
    }
}

@Composable
private fun SubtitlePanel(activity: PlayerActivity, s: PlayerState, close: () -> Unit) {
    PanelTitle("Subtitles", close)
    val tracks = remember(s.tracksVersion) { PlayerEngine.subtitleTracks() }
    var current by remember(s.tracksVersion) { mutableStateOf(PlayerEngine.currentSubtitleTrack()) }
    if (tracks.isEmpty()) Text("This video has no subtitles", color = Color(0x99FFFFFF), modifier = Modifier.padding(8.dp))
    tracks.forEach { t ->
        ChoiceRow(t.name, t.id == current, Icons.Filled.Subtitles) {
            PlayerEngine.selectSubtitleTrack(t.id)
            current = t.id
        }
    }
    Spacer(Modifier.height(4.dp))
    OutlinedButton(onClick = { activity.pickSubtitleFile() }, modifier = Modifier.fillMaxWidth()) {
        Text("Load a subtitle file (.srt, .ass, .vtt)")
    }
    Spacer(Modifier.height(8.dp))
    var delayMs by remember { mutableLongStateOf(PlayerEngine.subtitleDelayMs()) }
    DelayRow("Subtitle delay", delayMs, 100) {
        delayMs = it
        PlayerEngine.setSubtitleDelayMs(it)
    }
    Text(
        "Subtitle size is in Settings. Files with the same name as the video are loaded by themselves.",
        color = Color(0x99FFFFFF),
        fontSize = 12.sp,
        modifier = Modifier.padding(8.dp),
    )
}

@Composable
private fun SpeedPanel(s: PlayerState, close: () -> Unit) {
    PanelTitle("Playback speed", close)
    Text("${formatRate(s.rate)}x", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
    Slider(
        value = s.rate,
        onValueChange = { PlayerEngine.setRate((it * 20).toInt() / 20f) },
        valueRange = 0.25f..4f,
    )
    val presets = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f)
    presets.chunked(4).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            row.forEach { r ->
                FilterChip(selected = s.rate == r, onClick = { PlayerEngine.setRate(r) }, label = { Text("${formatRate(r)}x") })
            }
        }
    }
}

@Composable
private fun MorePanel(ui: PlayerUi, s: PlayerState, close: () -> Unit) {
    PanelTitle("More", close)
    ChoiceRow("Aspect ratio and zoom", false, Icons.Filled.AspectRatio) { ui.panel = Panel.ASPECT }
    val sleepLabel = when {
        s.sleepAtEnd -> "Sleep timer: end of video"
        s.sleepAtElapsedMs > 0 -> "Sleep timer: on"
        else -> "Sleep timer"
    }
    ChoiceRow(sleepLabel, false, Icons.Filled.Bedtime) { ui.panel = Panel.SLEEP }
    ChoiceRow(
        if (s.hwDecoding) "Decoder: hardware (tap for software)" else "Decoder: software (tap for hardware)",
        false,
        Icons.Filled.Memory,
    ) { PlayerEngine.switchDecoder(!s.hwDecoding) }
    var leave by remember { mutableStateOf(AppSettings.leaveMode) }
    val leaveLabel = when (leave) {
        LeaveMode.PIP -> "When you leave: picture-in-picture"
        LeaveMode.BACKGROUND -> "When you leave: keep playing audio"
        LeaveMode.PAUSE -> "When you leave: pause"
    }
    ChoiceRow(leaveLabel, false, Icons.Filled.Headphones) {
        leave = when (leave) {
            LeaveMode.PIP -> LeaveMode.BACKGROUND
            LeaveMode.BACKGROUND -> LeaveMode.PAUSE
            LeaveMode.PAUSE -> LeaveMode.PIP
        }
        AppSettings.leaveMode = leave
    }
    ChoiceRow("Video info", false, Icons.Filled.Info) { ui.panel = Panel.INFO }
}

@Composable
private fun AspectPanel(ui: PlayerUi, close: () -> Unit) {
    PanelTitle("Aspect ratio", close)
    var current by remember { mutableStateOf(PlayerEngine.currentScaleType) }
    PlayerUi.ASPECTS.forEach { (type, label) ->
        ChoiceRow(label, type == current && ui.zoom == 1f) {
            ui.setAspect(type)
            current = type
        }
    }
    Text("Pinch with two fingers to zoom and move the picture.", color = Color(0x99FFFFFF), fontSize = 12.sp, modifier = Modifier.padding(8.dp))
}

@Composable
private fun SleepPanel(s: PlayerState, close: () -> Unit) {
    PanelTitle("Sleep timer", close)
    ChoiceRow("Off", s.sleepAtElapsedMs == 0L && !s.sleepAtEnd) { PlayerEngine.setSleepTimer(0); close() }
    listOf(15, 30, 45, 60, 90).forEach { m ->
        ChoiceRow("$m minutes", false) { PlayerEngine.setSleepTimer(m); close() }
    }
    ChoiceRow("End of this video", s.sleepAtEnd) { PlayerEngine.setSleepAtEnd(true); close() }
    if (s.sleepAtElapsedMs > 0) {
        val left = s.sleepAtElapsedMs - android.os.SystemClock.elapsedRealtime()
        Text("Pauses in ${TimeFormat.clock(left)}", color = Color(0x99FFFFFF), modifier = Modifier.padding(8.dp))
    }
}

@Composable
private fun InfoPanel(s: PlayerState, close: () -> Unit) {
    PanelTitle("Video info", close)
    val item = s.item ?: return
    val rows = remember(s.tracksVersion) {
        val list = ArrayList<Pair<String, String>>()
        list += "Name" to item.title
        item.path?.let { p ->
            if (!item.isPrivate) list += "Location" to p
            val f = File(p)
            if (f.exists()) list += "Size" to Library.formatSize(f.length())
        }
        if (s.lengthMs > 0) list += "Length" to TimeFormat.clock(s.lengthMs)
        list += PlayerEngine.videoInfo()
        list
    }
    rows.forEach { (k, v) ->
        Column(Modifier.padding(vertical = 6.dp, horizontal = 4.dp)) {
            Text(k, color = Color(0x99FFFFFF), fontSize = 12.sp)
            Text(v, color = Color.White, fontSize = 14.sp)
        }
    }
}
