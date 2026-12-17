package com.bookshelf.reader.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.text.format.Formatter
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.bookshelf.reader.data.Book
import com.bookshelf.reader.data.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// ------------------------------------------------------------------ formatting

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatHoursMinutes(ms: Long): String {
    val totalMin = (ms / 60_000).coerceAtLeast(0)
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

fun progressLabel(book: Book): String = when {
    book.isFinished -> if (book.isAudio) "Finished listening" else "Finished"
    book.progress > 0f && book.isAudio && book.durationMs > 0 ->
        "${formatHoursMinutes((book.durationMs * (1f - book.progress)).toLong())} left"
    book.progress > 0f -> "${(book.progress * 100).roundToInt()}% read"
    book.isAudio && book.durationMs > 0 -> formatHoursMinutes(book.durationMs)
    else -> "New"
}

fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Hides status + navigation bars while [hidden] (swipe from edge to peek) and keeps the screen on. */
@Composable
fun ImmersiveMode(hidden: Boolean) {
    val view = LocalView.current
    DisposableEffect(hidden) {
        val window = view.context.findActivity()?.window
        view.keepScreenOn = true
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hidden) controller.hide(WindowInsetsCompat.Type.systemBars())
            else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            view.keepScreenOn = false
            if (window != null) {
                WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

// ------------------------------------------------------------------ covers

private object CoverCache {
    private val cache = LruCache<String, ImageBitmap>(150)
    fun get(path: String?): ImageBitmap? = path?.let { cache.get(it) }
    fun load(path: String): ImageBitmap? =
        BitmapFactory.decodeFile(path)?.asImageBitmap()?.also { cache.put(path, it) }
}

private val coverPalette = listOf(
    Color(0xFF1A73E8), Color(0xFFD93025), Color(0xFF188038), Color(0xFFE37400),
    Color(0xFF9334E6), Color(0xFF007B83), Color(0xFFB80672), Color(0xFF5F6368),
)

fun coverAspect(book: Book): Float = if (book.isAudio) 1f else 2f / 3f

@Composable
fun BookCover(book: Book, modifier: Modifier = Modifier, showBadge: Boolean = true) {
    val bitmap by produceState(initialValue = CoverCache.get(book.coverPath), book.coverPath) {
        val path = book.coverPath
        if (value == null && path != null) value = withContext(Dispatchers.IO) { CoverCache.load(path) }
    }
    val bg = coverPalette[Math.floorMod(book.title.hashCode(), coverPalette.size)]
    Box(
        modifier
            .aspectRatio(coverAspect(book))
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
    ) {
        val b = bitmap
        if (b != null) {
            Image(b, contentDescription = book.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Column(Modifier.fillMaxSize().padding(10.dp)) {
                Text(
                    book.title, color = Color.White, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall, maxLines = 5, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.weight(1f))
                if (book.author.isNotBlank()) {
                    Text(
                        book.author, color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (showBadge) {
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (book.format == BookFormat.AUDIO) {
                    Icon(Icons.Filled.Headphones, null, tint = Color.White, modifier = Modifier.size(10.dp))
                }
                Text(
                    if (book.format == BookFormat.AUDIO) " AUDIO" else book.format.name,
                    color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BookGridItem(book: Book, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp)
    ) {
        BookCover(book, Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        if (book.progress > 0f) {
            LinearProgressIndicator(
                progress = { book.progress },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            book.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        if (book.author.isNotBlank()) {
            Text(
                book.author, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Text(progressLabel(book), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun ContinueCard(book: Book, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.width(280.dp)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, Modifier.width(if (book.isAudio) 72.dp else 56.dp), showBadge = false)
            Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (book.author.isNotBlank()) {
                    Text(
                        book.author, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                LinearProgressIndicator(progress = { book.progress }, modifier = Modifier.fillMaxWidth())
                Text(progressLabel(book), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        action()
    }
}

// ------------------------------------------------------------------ dialogs

@Composable
fun NameDialog(title: String, initial: String, confirmLabel: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text.trim()); onDismiss() }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun EditBookDialog(book: Book, onSave: (String, String) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(book.title) }
    var author by remember { mutableStateOf(book.author) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(author, { author = it }, label = { Text(if (book.isAudio) "Author / narrator" else "Author") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title.trim(), author.trim()); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ShelfPickerDialog(vm: AppViewModel, book: Book, onDismiss: () -> Unit) {
    val shelves by vm.shelves.collectAsState()
    var selected by remember(book.id) { mutableStateOf(shelves.filter { book.id in it.bookIds }.map { it.id }.toSet()) }
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to shelves") },
        text = {
            Column {
                if (shelves.isEmpty()) {
                    Text("No shelves yet — create one below.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(shelves, key = { it.id }) { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable { selected = selected.toggle(s.id) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = s.id in selected, onCheckedChange = { selected = selected.toggle(s.id) })
                            Text(s.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${s.bookIds.size}", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        newName, { newName = it }, singleLine = true,
                        label = { Text("New shelf") }, modifier = Modifier.weight(1f)
                    )
                    IconButton(enabled = newName.isNotBlank(), onClick = {
                        vm.createShelf(newName) { id -> selected = selected + id }
                        newName = ""
                    }) { Icon(Icons.Filled.Add, "Create shelf") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.setBookShelves(book.id, selected); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private enum class ActionMode { SHEET, SHELVES, EDIT, DELETE }

/** Long-press menu for a book plus its follow-up dialogs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookActionsHost(vm: AppViewModel, book: Book?, onDismiss: () -> Unit, shelfId: Long? = null) {
    var mode by remember(book?.id) { mutableStateOf(ActionMode.SHEET) }
    if (book == null) return
    val context = LocalContext.current
    when (mode) {
        ActionMode.SHEET -> ModalBottomSheet(onDismissRequest = onDismiss) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BookCover(book, Modifier.width(56.dp), showBadge = false)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodySmall)
                    val extra = if (book.isAudio) " · ${formatHoursMinutes(book.durationMs)}" else ""
                    Text(
                        "${if (book.isAudio) "Audiobook" else book.format.name} · ${Formatter.formatShortFileSize(context, book.sizeBytes)}$extra",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SheetAction(
                if (book.isAudio) Icons.Filled.Headphones else Icons.Filled.MenuBook,
                if (book.isAudio) "Listen" else "Read"
            ) { onDismiss(); vm.openBook(book) }
            SheetAction(Icons.Filled.CollectionsBookmark, "Add to shelves") { mode = ActionMode.SHELVES }
            if (shelfId != null) {
                SheetAction(Icons.Filled.RemoveCircleOutline, "Remove from this shelf") {
                    vm.removeFromShelf(shelfId, book.id); onDismiss()
                }
            }
            SheetAction(Icons.Filled.Edit, "Edit title & author") { mode = ActionMode.EDIT }
            SheetAction(
                if (book.isFinished) Icons.Filled.Replay else Icons.Filled.CheckCircle,
                if (book.isFinished) "Mark as unread" else "Mark as finished"
            ) { vm.toggleFinished(book); onDismiss() }
            SheetAction(Icons.Filled.Delete, "Delete from library") { mode = ActionMode.DELETE }
            Spacer(Modifier.navigationBarsPadding().height(12.dp))
        }
        ActionMode.SHELVES -> ShelfPickerDialog(vm, book, onDismiss)
        ActionMode.EDIT -> EditBookDialog(book, onSave = { t, a -> vm.updateDetails(book.id, t, a) }, onDismiss = onDismiss)
        ActionMode.DELETE -> ConfirmDialog(
            title = "Delete this ${if (book.isAudio) "audiobook" else "book"}?",
            text = "“${book.title}” will be removed from your library, all shelves and this device.",
            confirmLabel = "Delete",
            onConfirm = { vm.deleteBook(book) },
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, null) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}
