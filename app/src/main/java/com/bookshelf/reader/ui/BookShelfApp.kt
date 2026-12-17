package com.bookshelf.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bookshelf.reader.data.BookFormat
import com.bookshelf.reader.ui.reader.AudioPlayerScreen
import com.bookshelf.reader.ui.reader.EpubReaderScreen
import com.bookshelf.reader.ui.reader.PdfReaderScreen
import com.bookshelf.reader.ui.reader.ReaderLoading

@Composable
fun BookShelfApp(vm: AppViewModel) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    BackHandler(enabled = vm.backStack.size > 1) { vm.back() }

    Surface(color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = vm.backStack.last(),
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "screen"
            ) { screen ->
                when (screen) {
                    Screen.Main -> MainScreen(vm)
                    is Screen.ShelfDetail -> ShelfDetailScreen(vm, screen.shelfId)
                    is Screen.Reader -> ReaderHost(vm, screen.bookId)
                }
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp)
            )
        }
    }
}

@Composable
private fun ReaderHost(vm: AppViewModel, bookId: Long) {
    val books by vm.books.collectAsState()
    val loaded by vm.loaded.collectAsState()
    val book = books.find { it.id == bookId }
    if (book == null) {
        if (loaded) LaunchedEffect(Unit) { vm.back() } else ReaderLoading()
        return
    }
    when (book.format) {
        BookFormat.PDF -> PdfReaderScreen(vm, book)
        BookFormat.EPUB -> EpubReaderScreen(vm, book)
        BookFormat.AUDIO -> AudioPlayerScreen(vm, book)
    }
}
