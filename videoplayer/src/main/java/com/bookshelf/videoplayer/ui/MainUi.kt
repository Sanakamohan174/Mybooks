@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.bookshelf.videoplayer.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import com.bookshelf.videoplayer.MainActivity
import com.bookshelf.videoplayer.PlayerActivity
import com.bookshelf.videoplayer.core.ResumeEntry
import com.bookshelf.videoplayer.core.SortKey
import com.bookshelf.videoplayer.core.SortOrder
import com.bookshelf.videoplayer.core.VideoItem
import com.bookshelf.videoplayer.data.ResumeStore
import com.bookshelf.videoplayer.data.Thumbnails
import com.bookshelf.videoplayer.player.QueueItem
import java.io.File

@Composable
fun MainUi(activity: MainActivity, vm: MainViewModel) {
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        vm.onDeleteResult(r.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(vm.pendingDelete) {
        vm.pendingDelete?.let { deleteLauncher.launch(IntentSenderRequest.Builder(it.sender).build()) }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.showSnackbar(it)
            vm.message = null
        }
    }
    BackHandler(enabled = vm.selection.isNotEmpty() || vm.pickingForPrivate || vm.searching || vm.stack.size > 1) { vm.back() }

    Box(Modifier.fillMaxSize()) {
        when (val s = vm.screen) {
            Screen.Home -> LibraryScreen(activity, vm, snackbar, folder = null)
            is Screen.Folder -> LibraryScreen(activity, vm, snackbar, folder = s)
            Screen.Private -> PrivateScreen(activity, vm, snackbar)
            Screen.Settings -> SettingsScreen(activity, vm)
        }
        vm.busy?.let { b ->
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
                    Column(Modifier.padding(24.dp).width(260.dp)) {
                        Text(b.label, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(16.dp))
                        LinearProgressIndicator(progress = { b.progress }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Text("${(b.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

fun queueOf(list: List<VideoItem>) = list.map { QueueItem(it.uri, it.path, it.name) }

fun thumbLoader(activity: MainActivity, uri: String, path: String?): suspend () -> android.graphics.Bitmap? = {
    if (uri.startsWith("content://")) Thumbnails.forUri(activity, uri) else path?.let { Thumbnails.forFile(File(it)) }
}

@Composable
private fun LibraryScreen(activity: MainActivity, vm: MainViewModel, snackbar: SnackbarHostState, folder: Screen.Folder?) {
    val resumeVersion by ResumeStore.version.collectAsState()
    var showNetwork by remember { mutableStateOf(false) }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            activity.startActivity(
                Intent(activity, PlayerActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        }
    }

    val list: List<VideoItem> = when {
        vm.searching -> com.bookshelf.videoplayer.core.Library.search(vm.allSorted, vm.query)
        folder != null -> vm.videosIn(folder.path)
        else -> vm.allSorted
    }
    val showFolders = folder == null && vm.foldersView && !vm.searching && !vm.pickingForPrivate

    Scaffold(
        topBar = {
            when {
                vm.selection.isNotEmpty() -> SelectionBar(activity, vm, list)
                vm.searching -> SearchBar(vm)
                else -> LibraryTopBar(
                    activity, vm, title = folder?.name ?: "Cine Player", isFolder = folder != null,
                    onOpenFile = { openFile.launch(arrayOf("video/*", "application/octet-stream", "*/*")) },
                    onNetwork = { showNetwork = true },
                )
            }
        },
        bottomBar = {
            if (vm.pickingForPrivate) {
                Surface(tonalElevation = 3.dp) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (vm.selection.isEmpty()) "Tap videos to choose them" else "${vm.selection.size} chosen",
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { vm.back() }) { Text("Cancel") }
                        Button(onClick = { vm.moveToPrivate(vm.selectedVideos()) }, enabled = vm.selection.isNotEmpty()) {
                            Icon(Icons.Filled.Lock, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Move")
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        when {
            !vm.hasPermission -> PermissionView(activity, pad)
            vm.loadedOnce && vm.videos.isEmpty() -> Box(Modifier.padding(pad)) {
                EmptyState(Icons.Filled.VideoLibrary, "No videos yet", "Videos you record, download or copy to this phone show up here.") {
                    Button(onClick = { openFile.launch(arrayOf("*/*")) }) { Text("Open a file") }
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
                if (vm.pickingForPrivate) {
                    item {
                        Text(
                            "Choose videos to move to your private folder. They'll disappear from your gallery and other apps.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                if (folder == null && !vm.searching && !vm.pickingForPrivate && vm.selection.isEmpty()) {
                    val cont = ResumeStore.continueWatching().also { resumeVersion.hashCode() }
                    if (cont.isNotEmpty()) {
                        item { ContinueRow(activity, cont) }
                    }
                    item {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = vm.foldersView, onClick = { vm.setFolders(true) }, label = { Text("Folders") })
                            FilterChip(selected = !vm.foldersView, onClick = { vm.setFolders(false) }, label = { Text("All videos") })
                        }
                    }
                }
                if (showFolders) {
                    items(vm.folders, key = { it.path }) { f ->
                        FolderRow(f) { vm.open(Screen.Folder(f.path, f.name)) }
                    }
                } else {
                    if (vm.searching && vm.query.isNotBlank() && list.isEmpty()) {
                        item { Text("No videos match \"${vm.query}\"", modifier = Modifier.padding(24.dp)) }
                    }
                    itemsIndexed(list, key = { _, v -> v.uri }) { i, v ->
                        val progress = ResumeStore.get(v.key)?.progress ?: 0f
                        val selecting = vm.selection.isNotEmpty() || vm.pickingForPrivate
                        VideoRow(
                            title = v.name,
                            subtitle = videoSubtitle(v.sizeBytes, v.width, v.height) + if (vm.searching) " · ${v.folderName}" else "",
                            thumbKey = v.uri,
                            loader = thumbLoader(activity, v.uri, v.path),
                            durationMs = v.durationMs,
                            progress = progress.also { resumeVersion.hashCode() },
                            selected = v.uri in vm.selection,
                            onClick = { if (selecting) vm.toggleSelect(v.uri) else activity.play(queueOf(list), i) },
                            onLongClick = { vm.toggleSelect(v.uri) },
                        )
                    }
                }
            }
        }
    }

    if (showNetwork) NetworkDialog(onDismiss = { showNetwork = false }) { url ->
        showNetwork = false
        activity.startActivity(Intent(activity, PlayerActivity::class.java).setData(Uri.parse(url)))
    }
}

@Composable
private fun LibraryTopBar(
    activity: MainActivity,
    vm: MainViewModel,
    title: String,
    isFolder: Boolean,
    onOpenFile: () -> Unit,
    onNetwork: () -> Unit,
) {
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
            if (isFolder) IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
        actions = {
            IconButton(onClick = { vm.searching = true }) { Icon(Icons.Filled.Search, contentDescription = "Search") }
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.Filled.Sort, contentDescription = "Sort") }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    val labels = listOf(SortKey.NAME to "Name", SortKey.DATE to "Date added", SortKey.SIZE to "Size", SortKey.LENGTH to "Length")
                    labels.forEach { (key, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            trailingIcon = { if (vm.sort.key == key) Icon(Icons.Filled.Check, contentDescription = null) },
                            onClick = {
                                // Picking the same key again flips the direction.
                                val asc = if (vm.sort.key == key) !vm.sort.ascending else key == SortKey.NAME
                                vm.setSortOrder(SortOrder(key, asc))
                                sortMenu = false
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(if (vm.sort.ascending) "Order: A to Z / oldest / smallest first" else "Order: Z to A / newest / largest first") },
                        onClick = { vm.setSortOrder(vm.sort.copy(ascending = !vm.sort.ascending)); sortMenu = false },
                    )
                }
            }
            if (!isFolder) IconButton(onClick = { vm.open(Screen.Private) }) { Icon(Icons.Filled.Lock, contentDescription = "Private folder") }
            Box {
                IconButton(onClick = { moreMenu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                    DropdownMenuItem(text = { Text("Open a file") }, onClick = { moreMenu = false; onOpenFile() })
                    DropdownMenuItem(text = { Text("Play a network stream") }, onClick = { moreMenu = false; onNetwork() })
                    DropdownMenuItem(text = { Text("Refresh") }, onClick = { moreMenu = false; Thumbnails.clear(); vm.load() })
                    DropdownMenuItem(text = { Text("Settings") }, onClick = { moreMenu = false; vm.open(Screen.Settings) })
                }
            }
        },
    )
}

@Composable
private fun SearchBar(vm: MainViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TopAppBar(
        navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search") } },
        title = {
            TextField(
                value = vm.query,
                onValueChange = { vm.query = it },
                placeholder = { Text("Search videos") },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        actions = {
            if (vm.query.isNotEmpty()) IconButton(onClick = { vm.query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
        },
    )
}

@Composable
private fun SelectionBar(activity: MainActivity, vm: MainViewModel, list: List<VideoItem>) {
    TopAppBar(
        navigationIcon = { IconButton(onClick = { vm.selection = emptySet() }) { Icon(Icons.Filled.Close, contentDescription = "Cancel") } },
        title = { Text("${vm.selection.size} selected") },
        actions = {
            IconButton(onClick = { vm.selection = list.map { it.uri }.toSet() }) { Icon(Icons.Filled.SelectAll, contentDescription = "Select all") }
            if (!vm.pickingForPrivate) {
                IconButton(onClick = { vm.moveToPrivate(vm.selectedVideos()) }) { Icon(Icons.Filled.Lock, contentDescription = "Move to private folder") }
                IconButton(onClick = { share(activity, vm.selectedVideos()) }) { Icon(Icons.Filled.Share, contentDescription = "Share") }
                IconButton(onClick = { vm.delete(vm.selectedVideos()) }) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
            }
        },
    )
}

private fun share(activity: MainActivity, items: List<VideoItem>) {
    if (items.isEmpty()) return
    val uris = ArrayList(items.map { Uri.parse(it.uri) })
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    intent.type = "video/*"
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    activity.startActivity(Intent.createChooser(intent, "Share"))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueRow(activity: MainActivity, entries: List<Pair<String, ResumeEntry>>) {
    Column(Modifier.padding(top = 8.dp, bottom = 8.dp)) {
        Text(
            "Continue watching",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(entries, key = { it.first }) { (key, e) ->
                Column(
                    Modifier
                        .width(180.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = { activity.play(listOf(QueueItem(e.uri, e.path, e.title)), 0) },
                            onLongClick = { ResumeStore.remove(key) },
                        )
                ) {
                    Thumb(e.uri, thumbLoader(activity, e.uri, e.path), Modifier.fillMaxWidth().aspectRatio(16f / 9f), progress = e.progress)
                    Text(e.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun PermissionView(activity: MainActivity, pad: PaddingValues) {
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        asked = true
        activity.refreshPermission()
    }
    val blocked = asked && !ActivityCompat.shouldShowRequestPermissionRationale(activity, activity.videoPermission)
    Box(Modifier.padding(pad)) {
        EmptyState(
            Icons.Filled.VideoLibrary,
            "Allow access to your videos",
            "Cine Player needs permission to show the videos on this phone. Nothing leaves your phone.",
        ) {
            if (blocked) {
                Button(onClick = {
                    activity.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
                    )
                }) { Text("Open app settings") }
            } else {
                Button(onClick = { launcher.launch(activity.videoPermission) }) { Text("Allow") }
            }
        }
    }
}

@Composable
private fun NetworkDialog(onDismiss: () -> Unit, onPlay: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Play a network stream") },
        text = {
            Column {
                Text("Paste a link to a video or stream (http, https, rtsp, rtmp, m3u8).", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = url, onValueChange = { url = it.trim() }, singleLine = true, placeholder = { Text("https://...") })
            }
        },
        confirmButton = {
            TextButton(onClick = { onPlay(url) }, enabled = url.contains("://")) { Text("Play") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
