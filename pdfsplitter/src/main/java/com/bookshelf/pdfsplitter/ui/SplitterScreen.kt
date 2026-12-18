package com.bookshelf.pdfsplitter.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookshelf.pdfsplitter.core.PlanResult
import com.bookshelf.pdfsplitter.core.SizeLimitResult
import com.bookshelf.pdfsplitter.core.SplitMode
import com.bookshelf.pdfsplitter.core.SplitPlan
import com.bookshelf.pdfsplitter.data.SavedFile
import com.bookshelf.pdfsplitter.data.Storage
import com.bookshelf.pdfsplitter.data.Thumbnails

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplitterScreen(vm: SplitterViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var pickFor by rememberSaveable { mutableStateOf<Tool?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.openPdf(uri, pickFor)
    }
    val pickPdf = { tool: Tool? -> pickFor = tool; picker.launch(arrayOf("application/pdf")) }
    val addPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addPagesFrom(uri)
    }
    var askDiscard by remember { mutableStateOf<(() -> Unit)?>(null) }
    /** Runs [action], first asking whether to drop edits that weren't saved. */
    val leaveEditor = { action: () -> Unit ->
        if (state.editor.changed) askDiscard = action else action()
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.clearMessage()
        }
    }

    when (state.screen) {
        is Screen.Done -> BackHandler { vm.backToReady() }
        Screen.Ready -> BackHandler { leaveEditor { vm.reset() } }
        else -> {}
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val name = state.pdf?.displayName
                    Text(if (name != null && state.screen == Screen.Ready) name else "PDF Splitter",
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    if (state.screen is Screen.Ready || state.screen is Screen.Done) {
                        IconButton(onClick = {
                            if (state.screen is Screen.Done) vm.backToReady() else leaveEditor { vm.reset() }
                        }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (state.screen == Screen.Ready) when (state.tool) {
                Tool.SPLIT -> SplitBar(state, onSplit = vm::split)
                Tool.EDIT -> EditBar(state, onSave = vm::saveEdits)
                Tool.READ -> {}
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val screen = state.screen) {
                Screen.Home -> HomeScreen(onPick = pickPdf)
                is Screen.Loading -> Centered {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(screen.message)
                }
                is Screen.Password -> {
                    HomeScreen(onPick = pickPdf)
                    PasswordDialog(screen, onSubmit = vm::submitPassword, onDismiss = vm::reset)
                }
                Screen.Ready -> Column(Modifier.fillMaxSize()) {
                    val tools = Tool.entries
                    TabRow(selectedTabIndex = tools.indexOf(state.tool)) {
                        tools.forEach { tool ->
                            Tab(
                                selected = state.tool == tool,
                                onClick = { vm.setTool(tool) },
                                text = { Text(toolLabel(tool)) },
                                icon = { Icon(toolIcon(tool), contentDescription = null) },
                            )
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        when (state.tool) {
                            Tool.READ -> ReaderScreen(state, vm.thumbnails)
                            Tool.SPLIT -> ReadyScreen(state, vm, onChange = { leaveEditor { pickPdf(null) } })
                            Tool.EDIT -> EditorScreen(state, vm, onAddPages = { addPicker.launch(arrayOf("application/pdf")) })
                        }
                    }
                }
                is Screen.Working -> WorkingScreen(screen, onCancel = vm::cancel)
                is Screen.Done -> DoneScreen(
                    screen,
                    onOpen = { vm.openPdf(it.uri, Tool.READ) },
                    onOpenElsewhere = { openPdf(context, it.uri) },
                    onShare = { share(context, listOf(it.uri)) },
                    onShareAll = { share(context, screen.files.map { it.uri }) },
                    onAgain = vm::backToReady,
                    onNew = { vm.reset(); pickPdf(null) },
                )
            }
        }
    }

    askDiscard?.let { action ->
        DiscardDialog(onDiscard = { askDiscard = null; action() }, onKeep = { askDiscard = null })
    }
}

private fun toolLabel(tool: Tool) = when (tool) {
    Tool.READ -> "Read"
    Tool.SPLIT -> "Split"
    Tool.EDIT -> "Edit"
}

private fun toolIcon(tool: Tool) = when (tool) {
    Tool.READ -> Icons.AutoMirrored.Filled.MenuBook
    Tool.SPLIT -> Icons.Filled.CallSplit
    Tool.EDIT -> Icons.Filled.Edit
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun HomeScreen(onPick: (Tool) -> Unit) {
    Centered {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(112.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("Read, split and edit PDFs", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Read a PDF, break it into smaller files, or turn, move, remove and mark up its pages. " +
                "Everything happens on your phone.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
        Tool.entries.forEach { tool ->
            val label = when (tool) {
                Tool.READ -> "Read a PDF"
                Tool.SPLIT -> "Split a PDF"
                Tool.EDIT -> "Edit a PDF"
            }
            if (tool == Tool.READ) {
                Button(onClick = { onPick(tool) }, modifier = Modifier.fillMaxWidth(0.8f),
                    contentPadding = PaddingValues(vertical = 14.dp)) {
                    Icon(toolIcon(tool), contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(label)
                }
            } else {
                OutlinedButton(onClick = { onPick(tool) }, modifier = Modifier.fillMaxWidth(0.8f),
                    contentPadding = PaddingValues(vertical = 14.dp)) {
                    Icon(toolIcon(tool), contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(label)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "New files are saved to ${Storage.shownFolder("…")}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PasswordDialog(screen: Screen.Password, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var password by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
        title = { Text("This PDF has a password") },
        text = {
            Column {
                Text(screen.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    isError = screen.wrong,
                    supportingText = if (screen.wrong) { { Text("That password didn't work.") } } else null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Text(
                    "The split files are saved without the password.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(password) }, enabled = password.isNotEmpty()) { Text("Open") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private val modes = listOf(
    SplitMode.EVERY_PAGE to "Every page",
    SplitMode.RANGES to "Page ranges",
    SplitMode.EVERY_N to "Every N pages",
    SplitMode.PICK to "Pick pages",
    SplitMode.BY_SIZE to "By size",
)

@Composable
private fun ReadyScreen(state: UiState, vm: SplitterViewModel, onChange: () -> Unit) {
    val pdf = state.pdf ?: return
    val context = LocalContext.current
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 96.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = full) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pdf.displayName, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${pdf.pageCount} ${if (pdf.pageCount == 1) "page" else "pages"} · " +
                                Formatter.formatShortFileSize(context, pdf.sizeBytes) +
                                if (pdf.password != null) " · unlocked" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onChange) { Text("Change") }
                }
            }
        }
        item(span = full) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                modes.forEach { (mode, label) ->
                    FilterChip(selected = state.mode == mode, onClick = { vm.setMode(mode) }, label = { Text(label) })
                }
            }
        }
        item(span = full) { ModeOptions(state, vm) }
        if (state.mode == SplitMode.PICK) {
            items((1..pdf.pageCount).toList(), key = { it }) { page ->
                PageTile(page, selected = page in state.picked, thumbnails = vm.thumbnails, onClick = { vm.togglePage(page) })
            }
        }
    }
}

@Composable
private fun ModeOptions(state: UiState, vm: SplitterViewModel) {
    val count = state.pdf?.pageCount ?: 0
    Column(Modifier.fillMaxWidth()) {
        when (state.mode) {
            SplitMode.EVERY_PAGE -> Hint("Each page becomes its own PDF: $count ${if (count == 1) "file" else "files"}.")
            SplitMode.RANGES -> {
                OutlinedTextField(
                    value = state.rangesText,
                    onValueChange = vm::setRanges,
                    label = { Text("Page ranges") },
                    placeholder = { Text("1-5, 6-10, 11-") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
                Hint("Each range becomes one PDF. Separate ranges with commas. \"11-\" means page 11 to the end.")
            }
            SplitMode.EVERY_N -> {
                OutlinedTextField(
                    value = state.everyNText,
                    onValueChange = vm::setEveryN,
                    label = { Text("Pages in each file") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Hint("Splits the PDF into equal parts. The last file holds whatever pages are left.")
            }
            SplitMode.PICK -> {
                val typedError = vm.pickedTextError(state)
                OutlinedTextField(
                    value = state.pickedText,
                    onValueChange = vm::setPickedText,
                    label = { Text("Pages") },
                    placeholder = { Text("1, 3, 5-8") },
                    singleLine = true,
                    isError = typedError != null,
                    supportingText = if (typedError != null) { { Text(typedError) } } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = state.pickOneFile, onCheckedChange = vm::setPickOneFile)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (state.pickOneFile) "Put the picked pages in one PDF" else "Save each picked page as its own PDF",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row {
                    TextButton(onClick = { vm.selectAll(true) }) { Text("Select all") }
                    TextButton(onClick = { vm.selectAll(false) }, enabled = state.picked.isNotEmpty()) { Text("Clear") }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${state.picked.size} picked",
                        modifier = Modifier.align(Alignment.CenterVertically),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Hint("Tap pages to pick them, or type page numbers above.")
            }
            SplitMode.BY_SIZE -> {
                OutlinedTextField(
                    value = state.maxMbText,
                    onValueChange = vm::setMaxMb,
                    label = { Text("Largest size of each file (MB)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.maxPagesText,
                    onValueChange = vm::setMaxPages,
                    label = { Text("Most pages in each file (optional)") },
                    placeholder = { Text("No page limit") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Hint(
                    "Keeps the pages in order and puts as many in each file as fit under the size. " +
                        "With a page limit too, each file stays under both. A single page that's bigger " +
                        "than the size limit gets a file of its own."
                )
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, start = 4.dp),
    )
}

@Composable
private fun PageTile(page: Int, selected: Boolean, thumbnails: Thumbnails?, onClick: () -> Unit) {
    val widthPx = with(LocalDensity.current) { 120.dp.roundToPx() }
    val bitmap by produceState<Bitmap?>(initialValue = thumbnails?.cached(page, widthPx), page, thumbnails) {
        if (value == null && thumbnails != null) value = thumbnails.render(page, widthPx)
    }
    val border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .border(border, RoundedCornerShape(6.dp))
                .padding(3.dp)
                .background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(4.dp))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = bitmap
            if (bmp != null) {
                Image(bmp.asImageBitmap(), contentDescription = "Page $page", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize())
            } else {
                Text("$page", style = MaterialTheme.typography.titleLarge, color = androidx.compose.ui.graphics.Color.Gray)
            }
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "Picked",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp)
                        .background(androidx.compose.ui.graphics.Color.White, CircleShape),
                )
            }
        }
        Text("$page", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun SplitBar(state: UiState, onSplit: () -> Unit) {
    val plan = state.plan
    val bySize = state.mode == SplitMode.BY_SIZE
    val sizeLimit = state.sizeLimit
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            if (bySize) when (sizeLimit) {
                is SizeLimitResult.Ok -> Text(
                    SplitPlan.describe(sizeLimit.limit) + ". The number of files depends on the pages' sizes.",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is SizeLimitResult.Error -> Text(sizeLimit.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else when (plan) {
                is PlanResult.Ok -> Text(
                    "Pages: " + SplitPlan.describe(plan.parts),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is PlanResult.Error -> Text(plan.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(8.dp))
            val files = (plan as? PlanResult.Ok)?.parts?.size ?: 0
            val enabled = if (bySize) sizeLimit is SizeLimitResult.Ok else files > 0
            Button(onClick = onSplit, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.CallSplit, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        bySize -> "Split by size"
                        files <= 1 -> "Save 1 PDF"
                        else -> "Split into $files PDFs"
                    }
                )
            }
            Text(
                "Saves to ${Storage.shownFolder(state.pdf?.baseName ?: "")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp).align(Alignment.CenterHorizontally),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WorkingScreen(screen: Screen.Working, onCancel: () -> Unit) {
    Centered {
        Text(screen.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        LinearProgressIndicator(
            progress = { if (screen.total == 0) 0f else screen.done.toFloat() / screen.total },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (screen.byPages) "Done ${screen.done} of ${screen.total} pages"
            else "Saved ${screen.done} of ${screen.total} files"
        )
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onCancel) {
            Icon(Icons.Filled.Close, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Cancel")
        }
    }
}

@Composable
private fun DoneScreen(
    screen: Screen.Done,
    onOpen: (SavedFile) -> Unit,
    onOpenElsewhere: (SavedFile) -> Unit,
    onShare: (SavedFile) -> Unit,
    onShareAll: () -> Unit,
    onAgain: () -> Unit,
    onNew: () -> Unit,
) {
    val context = LocalContext.current
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        if (screen.edited) "Saved your edited PDF"
                        else "Saved ${screen.files.size} ${if (screen.files.size == 1) "PDF" else "PDFs"}",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(screen.folder, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            screen.note?.let { note ->
                Spacer(Modifier.height(8.dp))
                Text(note, style = MaterialTheme.typography.bodyMedium,
                    color = if (screen.edited) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onShareAll) {
                    Icon(Icons.Filled.Share, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (screen.files.size == 1) "Share" else "Share all")
                }
                OutlinedButton(onClick = onAgain) { Text(if (screen.edited) "Keep editing" else "Split again") }
                OutlinedButton(onClick = onNew) { Text("New PDF") }
            }
            Text(
                "Tap a file to read it here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        items(screen.files, key = { it.uri.toString() }) { file ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(file) }) {
                Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${file.pages} ${if (file.pages == 1) "page" else "pages"} · ${Formatter.formatShortFileSize(context, file.bytes)}" +
                                if (file.overLimit) " · over the limit" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (file.overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onOpenElsewhere(file) }) { Icon(Icons.Filled.OpenInNew, contentDescription = "Open in another app") }
                    IconButton(onClick = { onShare(file) }) { Icon(Icons.Filled.Share, contentDescription = "Share") }
                }
            }
        }
    }
}

private fun openPdf(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No app on this phone can open PDFs.", Toast.LENGTH_LONG).show()
    }
}

private fun share(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    intent.type = "application/pdf"
    intent.clipData = ClipData.newRawUri("PDF", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, "Share PDF"))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No app to share with.", Toast.LENGTH_LONG).show()
    }
}
