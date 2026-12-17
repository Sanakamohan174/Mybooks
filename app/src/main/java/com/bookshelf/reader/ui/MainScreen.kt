package com.bookshelf.reader.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.bookshelf.reader.data.Book
import com.bookshelf.reader.data.BookFormat
import com.bookshelf.reader.data.Shelf
import com.bookshelf.reader.data.SortOrder

private enum class FormatFilter(val label: String) { ALL("All"), PDF("PDF"), EPUB("EPUB"), UNREAD("Not started"), READING("In progress"), FINISHED("Finished") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: AppViewModel) {
    val bookPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importBooks(uris)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importAudiobook(uris)
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.importAudioFolder(uri)
    }

    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showNewShelf by remember { mutableStateOf(false) }
    var showAudioMenu by remember { mutableStateOf(false) }
    val tab = vm.mainTab

    Scaffold(
        topBar = {
            Column {
                if (tab == 2) {
                    TopAppBar(title = { Text("Shelves") })
                } else {
                    LibraryTopBar(
                        vm = vm,
                        title = if (tab == 0) "Books" else "Audiobooks",
                        searching = searching,
                        query = query,
                        onQuery = { query = it },
                        onSearchToggle = { searching = !searching; if (!searching) query = "" },
                    )
                }
                if (vm.pendingImports > 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0, onClick = { vm.mainTab = 0 },
                    icon = { Icon(Icons.Filled.LibraryBooks, null) }, label = { Text("Books") }
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { vm.mainTab = 1 },
                    icon = { Icon(Icons.Filled.Headphones, null) }, label = { Text("Audiobooks") }
                )
                NavigationBarItem(
                    selected = tab == 2, onClick = { vm.mainTab = 2 },
                    icon = { Icon(Icons.Filled.CollectionsBookmark, null) }, label = { Text("Shelves") }
                )
            }
        },
        floatingActionButton = {
            when (tab) {
                0 -> ExtendedFloatingActionButton(
                    onClick = { bookPicker.launch(arrayOf("application/pdf", "application/epub+zip", "application/octet-stream")) },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Add books") }
                )
                1 -> ExtendedFloatingActionButton(
                    onClick = { showAudioMenu = true },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Add audiobook") }
                )
                else -> ExtendedFloatingActionButton(
                    onClick = { showNewShelf = true },
                    icon = { Icon(Icons.Filled.CreateNewFolder, null) },
                    text = { Text("New shelf") }
                )
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> LibraryContent(vm, audio = false, query = query) {
                    bookPicker.launch(arrayOf("application/pdf", "application/epub+zip", "application/octet-stream"))
                }
                1 -> LibraryContent(vm, audio = true, query = query) { showAudioMenu = true }
                else -> ShelvesContent(vm) { showNewShelf = true }
            }
        }
    }

    if (showNewShelf) {
        NameDialog("New shelf", "", "Create", onConfirm = { vm.createShelf(it) }, onDismiss = { showNewShelf = false })
    }
    if (showAudioMenu) {
        ModalBottomSheet(onDismissRequest = { showAudioMenu = false }) {
            Text(
                "Add an audiobook", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            ListItem(
                headlineContent = { Text("Choose a folder") },
                supportingContent = { Text("Every audio file in the folder becomes one audiobook, in order") },
                leadingContent = { Icon(Icons.Filled.Folder, null) },
                modifier = Modifier.combinedClickableSimple { showAudioMenu = false; folderPicker.launch(null) }
            )
            ListItem(
                headlineContent = { Text("Choose files") },
                supportingContent = { Text("Select one file, or all the parts of one book together (MP3, M4B, M4A, FLAC, OGG…)") },
                leadingContent = { Icon(Icons.Filled.AudioFile, null) },
                modifier = Modifier.combinedClickableSimple { showAudioMenu = false; audioPicker.launch(arrayOf("audio/*")) }
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableSimple(onClick: () -> Unit): Modifier = combinedClickable(onClick = onClick)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTopBar(
    vm: AppViewModel,
    title: String,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSearchToggle: () -> Unit,
) {
    var sortMenu by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            if (searching) {
                TextField(
                    value = query, onValueChange = onQuery, singleLine = true,
                    placeholder = { Text("Search title or author") },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Text(title)
            }
        },
        actions = {
            IconButton(onClick = onSearchToggle) {
                Icon(if (searching) Icons.Filled.Close else Icons.Filled.Search, "Search")
            }
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.Filled.Sort, "Sort") }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    SortOrder.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s.label) },
                            trailingIcon = { if (vm.sortOrder == s) Icon(Icons.Filled.Check, null) },
                            onClick = { vm.updateSortOrder(s); sortMenu = false }
                        )
                    }
                }
            }
        }
    )
}

fun List<Book>.sortedBy(order: SortOrder): List<Book> = when (order) {
    SortOrder.RECENT -> sortedWith(compareByDescending<Book> { it.lastOpenedAt }.thenByDescending { it.addedAt })
    SortOrder.ADDED -> sortedByDescending { it.addedAt }
    SortOrder.TITLE -> sortedWith(compareBy<Book, String>(String.CASE_INSENSITIVE_ORDER) { it.title })
    SortOrder.AUTHOR -> sortedWith(compareBy<Book, String>(String.CASE_INSENSITIVE_ORDER) { it.author.ifBlank { "\uFFFF" } }.thenBy { it.title })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryContent(vm: AppViewModel, audio: Boolean, query: String, onAdd: () -> Unit) {
    val all by vm.books.collectAsState()
    val loaded by vm.loaded.collectAsState()
    var filter by rememberSaveable(audio) { mutableStateOf(FormatFilter.ALL) }
    var selected by remember { mutableStateOf<Book?>(null) }
    val sort = vm.sortOrder

    val mine = remember(all, audio) { all.filter { it.isAudio == audio } }
    val shown = remember(mine, query, filter, sort) {
        mine.asSequence()
            .filter {
                query.isBlank() || it.title.contains(query, true) || it.author.contains(query, true)
            }
            .filter {
                when (filter) {
                    FormatFilter.ALL -> true
                    FormatFilter.PDF -> it.format == BookFormat.PDF
                    FormatFilter.EPUB -> it.format == BookFormat.EPUB
                    FormatFilter.UNREAD -> it.progress <= 0f
                    FormatFilter.READING -> it.progress > 0f && !it.isFinished
                    FormatFilter.FINISHED -> it.isFinished
                }
            }
            .toList()
            .sortedBy(sort)
    }
    val recent = remember(mine) {
        mine.filter { it.lastOpenedAt > 0 && !it.isFinished }.sortedByDescending { it.lastOpenedAt }.take(10)
    }
    val filters = if (audio) listOf(FormatFilter.ALL, FormatFilter.UNREAD, FormatFilter.READING, FormatFilter.FINISHED)
    else FormatFilter.entries.toList()

    if (loaded && mine.isEmpty()) {
        EmptyState(
            icon = if (audio) Icons.Filled.Headphones else Icons.Filled.LibraryBooks,
            title = if (audio) "No audiobooks yet" else "Your library is empty",
            message = if (audio) "Add a folder or audio files. Playback continues in the background with lock-screen controls."
            else "Add PDF and EPUB books from your phone. There's no limit — add as many as you like.",
        ) {
            FilledTonalButton(onClick = onAdd) { Text(if (audio) "Add audiobook" else "Add books") }
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (audio) 130.dp else 110.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (query.isBlank() && recent.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    if (audio) "Continue listening" else "Continue reading",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp)
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                    items(recent, key = { it.id }) { b -> ContinueCard(b) { vm.openBook(b) } }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filters.forEach { f ->
                        FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                    }
                }
                Text(
                    "${shown.size} ${if (audio) "audiobook" else "book"}${if (shown.size == 1) "" else "s"} · ${sort.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }
        }
        items(shown, key = { it.id }) { b ->
            BookGridItem(b, onClick = { vm.openBook(b) }, onLongClick = { selected = b })
        }
    }

    BookActionsHost(vm, selected, onDismiss = { selected = null })
}

// ------------------------------------------------------------------ shelves

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShelvesContent(vm: AppViewModel, onNew: () -> Unit) {
    val shelves by vm.shelves.collectAsState()
    val books by vm.books.collectAsState()
    val byId = remember(books) { books.associateBy { it.id } }
    var menuFor by remember { mutableStateOf<Shelf?>(null) }
    var renameFor by remember { mutableStateOf<Shelf?>(null) }
    var deleteFor by remember { mutableStateOf<Shelf?>(null) }

    if (shelves.isEmpty()) {
        EmptyState(
            Icons.Filled.CollectionsBookmark, "No shelves yet",
            "Group books and audiobooks into shelves — create as many as you want, and put a book on several shelves."
        ) { FilledTonalButton(onClick = onNew) { Text("Create a shelf") } }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(shelves, key = { it.id }) { s ->
                ShelfCard(
                    shelf = s,
                    books = s.bookIds.mapNotNull { byId[it] },
                    onClick = { vm.navigate(Screen.ShelfDetail(s.id)) },
                    onLongClick = { menuFor = s }
                )
            }
        }
    }

    menuFor?.let { s ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Text(s.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Rename") }, leadingContent = { Icon(Icons.Filled.Edit, null) },
                modifier = Modifier.combinedClickableSimple { renameFor = s; menuFor = null }
            )
            ListItem(
                headlineContent = { Text("Delete shelf") },
                supportingContent = { Text("Books stay in your library") },
                leadingContent = { Icon(Icons.Filled.Delete, null) },
                modifier = Modifier.combinedClickableSimple { deleteFor = s; menuFor = null }
            )
            Spacer(Modifier.height(32.dp))
        }
    }
    renameFor?.let { s ->
        NameDialog("Rename shelf", s.name, "Rename", onConfirm = { vm.renameShelf(s.id, it) }, onDismiss = { renameFor = null })
    }
    deleteFor?.let { s ->
        ConfirmDialog(
            "Delete “${s.name}”?", "The shelf is removed. The books stay in your library.", "Delete",
            onConfirm = { vm.deleteShelf(s.id) }, onDismiss = { deleteFor = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfCard(shelf: Shelf, books: List<Book>, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.CenterStart
        ) {
            val stack = books.take(3)
            if (stack.isEmpty()) {
                Icon(
                    Icons.Filled.CollectionsBookmark, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            stack.forEachIndexed { i, b ->
                BookCover(
                    b,
                    Modifier
                        .padding(start = 12.dp)
                        .offset(x = (i * 30).dp)
                        .zIndex((3 - i).toFloat())
                        .height(120.dp)
                        .shadow(4.dp, RoundedCornerShape(6.dp)),
                    showBadge = false
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(shelf.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${shelf.bookIds.size} item${if (shelf.bookIds.size == 1) "" else "s"}",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
