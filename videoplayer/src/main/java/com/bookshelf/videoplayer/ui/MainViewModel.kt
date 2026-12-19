package com.bookshelf.videoplayer.ui

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bookshelf.videoplayer.core.FolderInfo
import com.bookshelf.videoplayer.core.Library
import com.bookshelf.videoplayer.core.PrivateEntry
import com.bookshelf.videoplayer.core.SortOrder
import com.bookshelf.videoplayer.core.VideoItem
import com.bookshelf.videoplayer.data.AppSettings
import com.bookshelf.videoplayer.data.MediaRepository
import com.bookshelf.videoplayer.data.PrivateVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data class Folder(val path: String, val name: String) : Screen
    data object Private : Screen
    data object Settings : Screen
}

/** A delete that waits for Android's own "Allow Cine Player to delete?" dialog. */
sealed interface PendingDelete {
    val sender: IntentSender

    class Plain(override val sender: IntentSender, val count: Int) : PendingDelete
    class ForPrivate(override val sender: IntentSender, val entries: List<PrivateEntry>, val movedDirectly: Int) : PendingDelete
}

data class Busy(val label: String, val progress: Float)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    var hasPermission by mutableStateOf(false)
    var videos by mutableStateOf<List<VideoItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var loadedOnce by mutableStateOf(false)
        private set

    var stack by mutableStateOf(listOf<Screen>(Screen.Home))
        private set
    val screen: Screen get() = stack.last()

    var sort by mutableStateOf(AppSettings.sortOrder)
        private set
    var foldersView by mutableStateOf(AppSettings.foldersView)
        private set
    var searching by mutableStateOf(false)
    var query by mutableStateOf("")

    /** Selected video uris (library) or stored names (private folder). */
    var selection by mutableStateOf(setOf<String>())
    var pickingForPrivate by mutableStateOf(false)

    var vaultUnlocked by mutableStateOf(false)
    var keepVaultOpenOnce = false

    var pendingDelete by mutableStateOf<PendingDelete?>(null)
    var busy by mutableStateOf<Busy?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    val folders: List<FolderInfo> get() = Library.sortFolders(Library.groupByFolder(videos), sort)

    fun videosIn(path: String): List<VideoItem> = Library.sortVideos(videos.filter { it.folderPath == path }, sort)

    val allSorted: List<VideoItem> get() = Library.sortVideos(videos, sort)

    fun load() {
        if (!hasPermission) return
        loading = true
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { MediaRepository.loadVideos(getApplication(), AppSettings.showHidden) }.getOrDefault(emptyList())
            }
            videos = list
            loading = false
            loadedOnce = true
            val known = list.map { it.uri }.toSet()
            selection = selection.filter { it in known || screen == Screen.Private }.toSet()
        }
    }

    // ------------------------------------------------------------ navigation

    fun open(s: Screen) {
        selection = emptySet()
        searching = false
        query = ""
        stack = stack + s
    }

    /** Returns false when there is nothing left to go back to. */
    fun back(): Boolean {
        when {
            selection.isNotEmpty() -> selection = emptySet()
            pickingForPrivate -> {
                pickingForPrivate = false
            }
            searching -> {
                searching = false
                query = ""
            }
            stack.size > 1 -> stack = stack.dropLast(1)
            else -> return false
        }
        return true
    }

    fun setSortOrder(order: SortOrder) {
        sort = order
        AppSettings.sortOrder = order
    }

    fun setFolders(on: Boolean) {
        foldersView = on
        AppSettings.foldersView = on
    }

    fun toggleSelect(key: String) {
        selection = if (key in selection) selection - key else selection + key
    }

    fun startPickingForPrivate() {
        stack = listOf(Screen.Home)
        setFolders(false)
        selection = emptySet()
        pickingForPrivate = true
    }

    // ------------------------------------------------------------ actions

    fun selectedVideos(): List<VideoItem> = videos.filter { it.uri in selection }

    fun delete(items: List<VideoItem>) {
        if (items.isEmpty()) return
        val uris = items.map { Uri.parse(it.uri) }
        pendingDelete = PendingDelete.Plain(PrivateVault.deleteRequest(uris), items.size)
    }

    fun moveToPrivate(items: List<VideoItem>) {
        if (items.isEmpty()) return
        selection = emptySet()
        pickingForPrivate = false
        viewModelScope.launch {
            busy = Busy("Moving to private folder", 0f)
            val result = PrivateVault.moveIn(items) { p -> busy = Busy("Moving to private folder", p) }
            busy = null
            when {
                result.message != null -> message = result.message
                result.needsConfirm.isNotEmpty() -> {
                    pendingDelete = PendingDelete.ForPrivate(
                        PrivateVault.deleteRequest(result.needsConfirm.map { it.first }),
                        result.needsConfirm.map { it.second },
                        result.added.size - result.needsConfirm.size,
                    )
                }
                else -> {
                    message = moveMessage(result.added.size, result.failed.size)
                    load()
                }
            }
        }
    }

    private fun moveMessage(moved: Int, failed: Int): String = buildString {
        append(if (moved == 1) "1 video moved to your private folder" else "$moved videos moved to your private folder")
        if (failed > 0) append(". $failed couldn't be moved")
    }

    /** Android's delete dialog came back. */
    fun onDeleteResult(allowed: Boolean) {
        val p = pendingDelete ?: return
        pendingDelete = null
        when (p) {
            is PendingDelete.Plain -> {
                if (allowed) message = if (p.count == 1) "Video deleted" else "${p.count} videos deleted"
                selection = emptySet()
                load()
            }
            is PendingDelete.ForPrivate -> viewModelScope.launch {
                if (allowed) {
                    message = moveMessage(p.entries.size + p.movedDirectly, 0)
                } else {
                    PrivateVault.undoMoveIn(p.entries)
                    message = if (p.movedDirectly > 0) moveMessage(p.movedDirectly, p.entries.size)
                    else "Nothing was moved, because the originals have to be deleted to hide them."
                }
                load()
            }
        }
    }

    fun moveOutOfPrivate(entries: List<PrivateEntry>) {
        if (entries.isEmpty()) return
        selection = emptySet()
        viewModelScope.launch {
            busy = Busy("Moving back to your gallery", 0f)
            val n = PrivateVault.moveOut(entries) { p -> busy = Busy("Moving back to your gallery", p) }
            busy = null
            message = if (n == entries.size) {
                if (n == 1) "Moved back to your gallery" else "$n videos moved back to your gallery"
            } else "${entries.size - n} couldn't be moved back"
            load()
        }
    }

    fun deleteForever(entries: List<PrivateEntry>) {
        selection = emptySet()
        viewModelScope.launch {
            PrivateVault.deleteForever(entries)
            message = if (entries.size == 1) "Deleted for good" else "${entries.size} videos deleted for good"
        }
    }
}
