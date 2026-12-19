package com.bookshelf.videoplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bookshelf.videoplayer.player.PlayerEngine
import org.videolan.libvlc.util.VLCVideoLayout

/** VLC's video surface, attached while the screen is visible and detached when it is hidden. */
@Composable
fun VlcVideoView(modifier: Modifier = Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var layout by remember { mutableStateOf<VLCVideoLayout?>(null) }
    AndroidView(
        factory = { ctx -> VLCVideoLayout(ctx).also { layout = it } },
        modifier = modifier,
    )
    DisposableEffect(layout, lifecycle) {
        val l = layout
        if (l == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> PlayerEngine.attachView(l)
                    Lifecycle.Event.ON_STOP -> PlayerEngine.detachView(l)
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                PlayerEngine.detachView(l)
            }
        }
    }
}
