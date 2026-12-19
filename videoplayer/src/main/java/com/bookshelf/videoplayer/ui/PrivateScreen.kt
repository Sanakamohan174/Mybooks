@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.bookshelf.videoplayer.ui

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookshelf.videoplayer.MainActivity
import com.bookshelf.videoplayer.core.Library
import com.bookshelf.videoplayer.core.PinHasher
import com.bookshelf.videoplayer.core.PrivateEntry
import com.bookshelf.videoplayer.data.PrivateVault
import com.bookshelf.videoplayer.data.ResumeStore
import com.bookshelf.videoplayer.data.Thumbnails
import com.bookshelf.videoplayer.player.QueueItem
import kotlinx.coroutines.delay

@Composable
fun PrivateScreen(activity: MainActivity, vm: MainViewModel, snackbar: SnackbarHostState) {
    // No screenshots, screen recording or app-switcher preview while the private folder is open.
    DisposableEffect(Unit) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    var hasPin by remember { mutableStateOf(PrivateVault.hasPin) }
    when {
        !hasPin -> PinSetup(activity, onBack = { vm.back() }) {
            hasPin = true
            vm.vaultUnlocked = true
        }
        !vm.vaultUnlocked -> PinUnlock(activity, onBack = { vm.back() }) { vm.vaultUnlocked = true }
        else -> PrivateList(activity, vm, snackbar)
    }
}

@Composable
private fun PrivateList(activity: MainActivity, vm: MainViewModel, snackbar: SnackbarHostState) {
    val entries by PrivateVault.entries.collectAsState()
    val resumeVersion by ResumeStore.version.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var changePin by remember { mutableStateOf(false) }
    val selected = entries.filter { it.storedName in vm.selection }

    if (changePin) {
        PinSetup(activity, onBack = { changePin = false }, changing = true) {
            changePin = false
            vm.message = "PIN changed"
        }
        return
    }

    Scaffold(
        topBar = {
            if (vm.selection.isNotEmpty()) {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = { vm.selection = emptySet() }) { Icon(Icons.Filled.Close, contentDescription = "Cancel") } },
                    title = { Text("${vm.selection.size} selected") },
                    actions = {
                        IconButton(onClick = { vm.selection = entries.map { it.storedName }.toSet() }) { Icon(Icons.Filled.SelectAll, contentDescription = "Select all") }
                        IconButton(onClick = { vm.moveOutOfPrivate(selected) }) { Icon(Icons.Filled.Unarchive, contentDescription = "Move back to gallery") }
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.DeleteForever, contentDescription = "Delete for good") }
                    },
                )
            } else {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                    title = { Text("Private folder", fontWeight = FontWeight.SemiBold) },
                    actions = {
                        IconButton(onClick = { vm.vaultUnlocked = false; vm.back() }) { Icon(Icons.Filled.Lock, contentDescription = "Lock now") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Change PIN") }, onClick = { menu = false; changePin = true })
                                if (activity.canUseFingerprint) {
                                    var bio by remember { mutableStateOf(PrivateVault.fingerprintEnabled) }
                                    DropdownMenuItem(
                                        text = { Text("Unlock with fingerprint") },
                                        trailingIcon = { Switch(checked = bio, onCheckedChange = null) },
                                        onClick = {
                                            bio = !bio
                                            PrivateVault.fingerprintEnabled = bio
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (vm.selection.isEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { vm.startPickingForPrivate() },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Add videos") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        if (entries.isEmpty()) {
            Box(Modifier.padding(pad)) {
                EmptyState(
                    Icons.Filled.Lock,
                    "Your private folder is empty",
                    "Videos you add here are hidden from your gallery, file managers and other apps, and need your PIN to open. " +
                        "In your library, long-press videos and tap the lock icon, or tap Add videos.",
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
                item {
                    Text(
                        "Hidden from your gallery and other apps. They stay on this phone only: if you uninstall Cine Player, " +
                            "choose to keep its data, or move them back first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                itemsIndexed(entries, key = { _, e -> e.storedName }) { i, e ->
                    val file = PrivateVault.fileOf(e)
                    VideoRow(
                        title = e.displayName,
                        subtitle = videoSubtitle(e.sizeBytes, e.width, e.height),
                        thumbKey = file.absolutePath,
                        loader = { Thumbnails.forFile(file) },
                        durationMs = e.durationMs,
                        progress = (ResumeStore.get(file.absolutePath)?.progress ?: 0f).also { resumeVersion.hashCode() },
                        selected = e.storedName in vm.selection,
                        onClick = {
                            if (vm.selection.isNotEmpty()) vm.toggleSelect(e.storedName)
                            else activity.play(entries.map { privateItem(it) }, i, private = true)
                        },
                        onLongClick = { vm.toggleSelect(e.storedName) },
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete for good?") },
            text = { Text("${selected.size} video${if (selected.size == 1) "" else "s"} (${Library.formatSize(selected.sumOf { it.sizeBytes })}) will be deleted from this phone. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteForever(selected) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

fun privateItem(e: PrivateEntry): QueueItem {
    val f = PrivateVault.fileOf(e)
    return QueueItem(uri = android.net.Uri.fromFile(f).toString(), path = f.absolutePath, title = e.displayName, isPrivate = true)
}

// ---------------------------------------------------------------- PIN screens

@Composable
private fun PinSetup(activity: MainActivity, onBack: () -> Unit, changing: Boolean = false, onDone: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var askFingerprint by remember { mutableStateOf(false) }

    if (askFingerprint) {
        AlertDialog(
            onDismissRequest = { askFingerprint = false; onDone() },
            title = { Text("Unlock with fingerprint too?") },
            text = { Text("You can open the private folder with your fingerprint or face. Your PIN always works as well.") },
            confirmButton = { TextButton(onClick = { PrivateVault.fingerprintEnabled = true; askFingerprint = false; onDone() }) { Text("Yes") } },
            dismissButton = { TextButton(onClick = { PrivateVault.fingerprintEnabled = false; askFingerprint = false; onDone() }) { Text("Not now") } },
        )
    }

    PinPad(
        title = when {
            first == null && changing -> "Choose a new PIN"
            first == null -> "Create a PIN for your private folder"
            else -> "Enter the same PIN again"
        },
        subtitle = error ?: if (first == null) "4 to 8 digits. Keep it safe: without it the private videos can't be opened." else "",
        isError = error != null,
        pin = pin,
        maxLength = PinHasher.MAX_LENGTH,
        onBack = onBack,
        onDigit = {
            error = null
            if (pin.length < PinHasher.MAX_LENGTH) pin += it
        },
        onDelete = { pin = pin.dropLast(1) },
        confirmLabel = "Next",
        onConfirm = {
            when {
                !PinHasher.isValidPin(pin) -> error = "Use 4 to 8 digits"
                first == null -> {
                    first = pin
                    pin = ""
                }
                first != pin -> {
                    error = "The PINs didn't match. Start again."
                    first = null
                    pin = ""
                }
                else -> {
                    PrivateVault.setPin(pin)
                    if (!changing && activity.canUseFingerprint) askFingerprint = true else onDone()
                }
            }
        },
        fingerprint = null,
    )
}

@Composable
private fun PinUnlock(activity: MainActivity, onBack: () -> Unit, onUnlocked: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var wrong by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var waitUntil by remember { mutableStateOf(0L) }
    val bio = PrivateVault.fingerprintEnabled && activity.canUseFingerprint

    LaunchedEffect(Unit) { if (bio) activity.askFingerprint(onUnlocked) }
    LaunchedEffect(waitUntil) {
        while (System.currentTimeMillis() < waitUntil) {
            error = "Too many tries. Wait ${(waitUntil - System.currentTimeMillis()) / 1000 + 1} s"
            delay(500)
        }
        if (waitUntil > 0) error = null
    }

    fun tryPin(p: String) {
        if (System.currentTimeMillis() < waitUntil) return
        if (PrivateVault.checkPin(p)) {
            onUnlocked()
        } else {
            wrong++
            pin = ""
            error = "Wrong PIN"
            // Slow down guessing after 5 wrong tries.
            if (wrong >= 5) waitUntil = System.currentTimeMillis() + 30_000L * (wrong - 4)
        }
    }

    PinPad(
        title = "Private folder",
        subtitle = error ?: "Enter your PIN",
        isError = error != null,
        pin = pin,
        maxLength = PinHasher.MAX_LENGTH,
        onBack = onBack,
        onDigit = {
            error = null
            if (pin.length < PinHasher.MAX_LENGTH) pin += it
            // Check as soon as as many digits as the PIN has are typed, like a phone's lock screen.
            if (pin.length == PrivateVault.pinLength) tryPin(pin)
        },
        onDelete = { pin = pin.dropLast(1) },
        confirmLabel = "OK",
        onConfirm = { tryPin(pin) },
        fingerprint = if (bio) ({ activity.askFingerprint(onUnlocked) }) else null,
    )
}

@Composable
private fun PinPad(
    title: String,
    subtitle: String,
    isError: Boolean,
    pin: String,
    maxLength: Int,
    onBack: () -> Unit,
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    fingerprint: (() -> Unit)?,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                title = { },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.height(44.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(vertical = 16.dp)) {
                val dots = maxOf(4, pin.length)
                repeat(dots) { i ->
                    Box(
                        Modifier.size(14.dp).clip(CircleShape).background(
                            if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val rows = listOf("123", "456", "789")
            rows.forEach { r ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    r.forEach { c -> PinKey(c.toString()) { onDigit(c) } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (fingerprint != null) {
                    Box(Modifier.size(72.dp).clip(CircleShape).clickable(onClick = fingerprint), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Fingerprint, contentDescription = "Use fingerprint", modifier = Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    Box(Modifier.size(72.dp).clip(CircleShape).clickable(onClick = onDelete), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Backspace, contentDescription = "Delete digit")
                    }
                }
                PinKey("0") { onDigit('0') }
                Box(Modifier.size(72.dp).clip(CircleShape).clickable(onClick = onConfirm), contentAlignment = Alignment.Center) {
                    Text(confirmLabel, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (fingerprint != null) {
                TextButton(onClick = onDelete) { Text("Delete digit") }
            }
            if (pin.length > maxLength) Spacer(Modifier.width(0.dp))
        }
    }
}

@Composable
private fun PinKey(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 26.sp, fontWeight = FontWeight.Medium)
    }
}
