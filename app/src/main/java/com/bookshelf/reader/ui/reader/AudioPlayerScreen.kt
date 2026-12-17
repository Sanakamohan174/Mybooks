package com.bookshelf.reader.ui.reader

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bookshelf.reader.audio.PlaybackService
import com.bookshelf.reader.audio.SleepTimer
import com.bookshelf.reader.data.Book
import com.bookshelf.reader.data.Track
import com.bookshelf.reader.ui.AppViewModel
import com.bookshelf.reader.ui.BookCover
import com.bookshelf.reader.ui.formatDuration
import com.bookshelf.reader.ui.formatHoursMinutes
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

private data class PlayerUi(
    val playing: Boolean = false,
    val index: Int = 0,
    val position: Long = 0,
    val duration: Long = 0,
    val buffering: Boolean = false,
)

private val SPEEDS = listOf(0.75f, 1f, 1.1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

@Composable
private fun rememberMediaController(): MediaController? {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            { controller = runCatching { future.get() }.getOrNull() },
            ContextCompat.getMainExecutor(context)
        )
        onDispose {
            controller = null
            MediaController.releaseFuture(future)
        }
    }
    return controller
}

private fun Track.toMediaItem(book: Book): MediaItem =
    MediaItem.Builder()
        .setMediaId("${book.id}:$index")
        .setRequestMetadata(
            MediaItem.RequestMetadata.Builder().setMediaUri(Uri.fromFile(File(path))).build()
        )
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(book.author.ifBlank { null })
                .setAlbumTitle(book.title)
                .setArtworkUri(book.coverPath?.let { Uri.fromFile(File(it)) })
                .build()
        )
        .build()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerScreen(vm: AppViewModel, book: Book) {
    val context = LocalContext.current
    val controller = rememberMediaController()
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var ui by remember { mutableStateOf(PlayerUi()) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    var showTracks by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var speedMenu by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }

    // Tick the sleep countdown label once a second.
    var tick by remember { mutableStateOf(0L) }
    LaunchedEffect(SleepTimer.endsAt) {
        while (SleepTimer.endsAt > 0) {
            tick = System.currentTimeMillis()
            delay(1000)
        }
    }

    // Lock-screen / notification controls need this on Android 13+.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    LaunchedEffect(book.id) { tracks = vm.loadTracks(book.id) }

    // Hand the book to the player (unless it's already the one playing).
    LaunchedEffect(controller, tracks) {
        val c = controller ?: return@LaunchedEffect
        val t = tracks ?: return@LaunchedEffect
        if (t.isEmpty()) return@LaunchedEffect
        val current = c.currentMediaItem?.mediaId
        if (current == null || !current.startsWith("${book.id}:") || c.mediaItemCount != t.size) {
            val idx = book.position.substringBefore(':').toIntOrNull()?.coerceIn(0, t.lastIndex) ?: 0
            var pos = book.position.substringAfter(':', "0").toLongOrNull() ?: 0L
            if (book.isFinished) pos = 0L
            c.setMediaItems(t.map { it.toMediaItem(book) }, if (book.isFinished) 0 else idx, pos)
            c.prepare()
        }
        c.setPlaybackSpeed(vm.playbackSpeed)
    }

    // Poll player state for a smooth progress bar.
    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        while (true) {
            ui = PlayerUi(
                playing = c.isPlaying,
                index = c.currentMediaItemIndex.coerceAtLeast(0),
                position = c.currentPosition.coerceAtLeast(0),
                duration = c.duration.takeIf { it > 0 } ?: 0L,
                buffering = c.playbackState == androidx.media3.common.Player.STATE_BUFFERING,
            )
            delay(300)
        }
    }

    val t = tracks
    val trackCount = t?.size ?: 0
    val totalMs = t?.sumOf { it.durationMs } ?: book.durationMs
    val beforeMs = t?.take(ui.index)?.sumOf { it.durationMs } ?: 0L
    val elapsedMs = beforeMs + ui.position
    val trackTitle = t?.getOrNull(ui.index)?.title ?: ""

    Scaffold(
        topBar = {
            ReaderTopBar(
                title = "Now playing", subtitle = null, onBack = { vm.back() },
                container = MaterialTheme.colorScheme.surface, content = MaterialTheme.colorScheme.onSurface
            ) {
                IconButton(onClick = {
                    val c = controller ?: return@IconButton
                    vm.addBookmark(
                        book.id, "${c.currentMediaItemIndex}:${c.currentPosition}",
                        "Track ${c.currentMediaItemIndex + 1} · ${formatDuration(c.currentPosition)}",
                        if (totalMs > 0) elapsedMs.toFloat() / totalMs else 0f
                    )
                }) { Icon(Icons.Filled.BookmarkAdd, "Bookmark this moment") }
                IconButton(onClick = { showBookmarks = true }) { Icon(Icons.Filled.Bookmarks, "Bookmarks") }
                IconButton(onClick = { showTracks = true }) { Icon(Icons.Filled.QueueMusic, "Chapters") }
            }
        }
    ) { padding ->
        if (controller == null || t == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(12.dp))
            BookCover(
                book,
                Modifier
                    .fillMaxWidth(0.78f)
                    .widthIn(max = 360.dp)
                    .shadow(12.dp, MaterialTheme.shapes.medium),
                showBadge = false
            )
            Spacer(Modifier.height(20.dp))
            Text(
                book.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            if (book.author.isNotBlank()) {
                Text(book.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (trackCount > 1) "${ui.index + 1} of $trackCount · $trackTitle" else trackTitle,
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { showTracks = true }
            )

            Spacer(Modifier.height(16.dp))
            val dur = ui.duration.coerceAtLeast(1)
            val shownPos = seeking?.let { (it * dur).toLong() } ?: ui.position
            Slider(
                value = seeking ?: (ui.position.toFloat() / dur).coerceIn(0f, 1f),
                onValueChange = { seeking = it },
                onValueChangeFinished = {
                    seeking?.let { controller.seekTo((it * dur).toLong()) }
                    seeking = null
                }
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatDuration(shownPos), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text("-${formatDuration(ui.duration - shownPos)}", style = MaterialTheme.typography.labelMedium)
            }

            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { controller.seekToPreviousMediaItem() }, enabled = ui.index > 0) {
                    Icon(Icons.Filled.SkipPrevious, "Previous chapter", Modifier.size(32.dp))
                }
                IconButton(onClick = { controller.seekBack() }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.FastRewind, "Back 15 seconds", Modifier.size(30.dp))
                    }
                }
                FilledIconButton(
                    onClick = { if (controller.isPlaying) controller.pause() else controller.play() },
                    modifier = Modifier.size(76.dp)
                ) {
                    if (ui.buffering && !ui.playing) {
                        CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
                    } else {
                        Icon(
                            if (ui.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (ui.playing) "Pause" else "Play", Modifier.size(44.dp)
                        )
                    }
                }
                IconButton(onClick = { controller.seekForward() }) {
                    Icon(Icons.Filled.FastForward, "Forward 30 seconds", Modifier.size(30.dp))
                }
                IconButton(onClick = { controller.seekToNextMediaItem() }, enabled = ui.index < trackCount - 1) {
                    Icon(Icons.Filled.SkipNext, "Next chapter", Modifier.size(32.dp))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Text("-15s", style = MaterialTheme.typography.labelSmall)
                Text("+30s", style = MaterialTheme.typography.labelSmall)
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    AssistChip(
                        onClick = { speedMenu = true },
                        label = { Text("${trimSpeed(vm.playbackSpeed)}×") },
                        leadingIcon = { Icon(Icons.Filled.Speed, null) }
                    )
                    DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                        SPEEDS.forEach { sp ->
                            DropdownMenuItem(
                                text = { Text("${trimSpeed(sp)}×" + if (sp == vm.playbackSpeed) "  ✓" else "") },
                                onClick = {
                                    vm.updatePlaybackSpeed(sp)
                                    controller.setPlaybackSpeed(sp)
                                    speedMenu = false
                                }
                            )
                        }
                    }
                }
                Box {
                    val sleepLabel = when {
                        SleepTimer.endOfTrack -> "End of chapter"
                        SleepTimer.endsAt > 0 -> "Sleep ${sleepRemaining(tick)}"
                        else -> "Sleep timer"
                    }
                    AssistChip(
                        onClick = { sleepMenu = true },
                        label = { Text(sleepLabel) },
                        leadingIcon = { Icon(Icons.Filled.Bedtime, null) }
                    )
                    DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                        listOf(5, 15, 30, 45, 60, 90).forEach { m ->
                            DropdownMenuItem(text = { Text("$m minutes") }, onClick = { SleepTimer.start(m); sleepMenu = false })
                        }
                        DropdownMenuItem(text = { Text("End of chapter") }, onClick = { SleepTimer.startEndOfTrack(); sleepMenu = false })
                        if (SleepTimer.endsAt > 0 || SleepTimer.endOfTrack) {
                            DropdownMenuItem(text = { Text("Turn off") }, onClick = { SleepTimer.cancel(); sleepMenu = false })
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            if (totalMs > 0) {
                LinearProgressIndicator(
                    progress = { (elapsedMs.toFloat() / totalMs).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "${formatHoursMinutes(totalMs - elapsedMs)} left in book · ${((elapsedMs.toFloat() / totalMs) * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showTracks && t != null) {
        ModalBottomSheet(onDismissRequest = { showTracks = false }) {
            Text("Chapters", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
            HorizontalDivider(Modifier.padding(top = 8.dp))
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = (ui.index - 3).coerceAtLeast(0))
            LazyColumn(state = listState, modifier = Modifier.heightIn(max = 560.dp)) {
                itemsIndexed(t) { i, track ->
                    val current = i == ui.index
                    ListItem(
                        headlineContent = {
                            Text(track.title, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = { Text(formatDuration(track.durationMs)) },
                        leadingContent = {
                            if (current) Icon(Icons.Filled.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                            else Text("${i + 1}", style = MaterialTheme.typography.labelLarge)
                        },
                        colors = if (current) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                        else ListItemDefaults.colors(),
                        modifier = Modifier.clickable {
                            controller?.seekTo(i, 0)
                            controller?.play()
                            showTracks = false
                        }
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showBookmarks) {
        BookmarksSheet(
            vm = vm, bookId = book.id, currentLabel = "this moment",
            onAddCurrent = { done ->
                val c = controller
                if (c != null) {
                    vm.addBookmark(
                        book.id, "${c.currentMediaItemIndex}:${c.currentPosition}",
                        "Track ${c.currentMediaItemIndex + 1} · ${formatDuration(c.currentPosition)}",
                        if (totalMs > 0) elapsedMs.toFloat() / totalMs else 0f, done
                    )
                }
            },
            onJump = { m ->
                val idx = m.position.substringBefore(':').toIntOrNull() ?: 0
                val pos = m.position.substringAfter(':', "0").toLongOrNull() ?: 0L
                controller?.seekTo(idx.coerceIn(0, (trackCount - 1).coerceAtLeast(0)), pos)
                controller?.play()
            },
            onDismiss = { showBookmarks = false }
        )
    }
}

private fun trimSpeed(s: Float): String =
    if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString().trimEnd('0')

private fun sleepRemaining(now: Long): String {
    val ms = (SleepTimer.endsAt - maxOf(now, System.currentTimeMillis())).coerceAtLeast(0)
    return formatDuration(ms)
}
