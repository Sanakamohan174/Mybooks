package com.bookshelf.reader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bookshelf.reader.data.Book

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShelfDetailScreen(vm: AppViewModel, shelfId: Long) {
    val shelves by vm.shelves.collectAsState()
    val books by vm.books.collectAsState()
    val shelf = shelves.find { it.id == shelfId }
    if (shelf == null) {
        LaunchedEffect(Unit) { vm.back() }
        return
    }
    val byId = remember(books) { books.associateBy { it.id } }
    val shelfBooks = remember(shelf, byId) { shelf.bookIds.mapNotNull { byId[it] } }
    var selected by remember { mutableStateOf<Book?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(shelf.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${shelfBooks.size} item${if (shelfBooks.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = {
                    IconButton(onClick = { showRename = true }) { Icon(Icons.Filled.Edit, "Rename shelf") }
                    IconButton(onClick = { showDelete = true }) { Icon(Icons.Filled.Delete, "Delete shelf") }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showPicker = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Add to shelf") }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (shelfBooks.isEmpty()) {
                EmptyState(
                    Icons.Filled.CollectionsBookmark, "This shelf is empty",
                    "Add books and audiobooks from your library."
                ) { FilledTonalButton(onClick = { showPicker = true }) { Text("Add to shelf") } }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(110.dp),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(shelfBooks, key = { it.id }) { b ->
                        BookGridItem(b, onClick = { vm.openBook(b) }, onLongClick = { selected = b })
                    }
                }
            }
        }
    }

    BookActionsHost(vm, selected, onDismiss = { selected = null }, shelfId = shelfId)

    if (showPicker) {
        AddBooksDialog(
            candidates = books.filter { it.id !in shelf.bookIds },
            onAdd = { vm.addBooksToShelf(shelfId, it) },
            onDismiss = { showPicker = false }
        )
    }
    if (showRename) {
        NameDialog("Rename shelf", shelf.name, "Rename", onConfirm = { vm.renameShelf(shelfId, it) }, onDismiss = { showRename = false })
    }
    if (showDelete) {
        ConfirmDialog(
            "Delete “${shelf.name}”?", "The shelf is removed. The books stay in your library.", "Delete",
            onConfirm = { vm.deleteShelf(shelfId) }, onDismiss = { showDelete = false }
        )
    }
}

@Composable
private fun AddBooksDialog(candidates: List<Book>, onAdd: (Set<Long>) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf(emptySet<Long>()) }
    var query by remember { mutableStateOf("") }
    val shown = remember(candidates, query) {
        candidates.filter { query.isBlank() || it.title.contains(query, true) || it.author.contains(query, true) }
            .sortedWith(compareBy<Book, String>(String.CASE_INSENSITIVE_ORDER) { it.title })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to shelf") },
        text = {
            Column {
                OutlinedTextField(
                    query, { query = it }, singleLine = true, label = { Text("Search") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (candidates.isEmpty()) {
                    Text("Everything in your library is already on this shelf.", Modifier.padding(top = 12.dp))
                }
                LazyColumn(Modifier.heightIn(max = 380.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.id }) { b ->
                        Row(
                            Modifier.fillMaxWidth().clickable { chosen = chosen.toggle(b.id) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = b.id in chosen, onCheckedChange = { chosen = chosen.toggle(b.id) })
                            BookCover(b, Modifier.width(32.dp), showBadge = false)
                            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                                Text(b.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (b.isAudio) "Audiobook" else b.format.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = { onAdd(chosen); onDismiss() }) {
                Text(if (chosen.isEmpty()) "Add" else "Add ${chosen.size}")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
