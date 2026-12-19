package com.bookshelf.videoplayer.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** The numbers behind the player's swipe and pinch gestures, kept free of Android so they can be unit tested. */
object GestureMath {

    /** How much time one full-width horizontal swipe covers: a fifth of the video, between 1 and 5 minutes. */
    fun msPerScreenWidth(lengthMs: Long): Long =
        if (lengthMs <= 0) 60_000L else (lengthMs / 5).coerceIn(60_000L, 300_000L)

    /** Target time for a horizontal swipe of [fractionOfWidth] (negative = left) started at [startMs]. */
    fun seekTarget(startMs: Long, lengthMs: Long, fractionOfWidth: Float): Long {
        val delta = (msPerScreenWidth(lengthMs) * fractionOfWidth).toLong()
        val target = startMs + delta
        val max = if (lengthMs > 0) lengthMs - 500 else Long.MAX_VALUE
        return target.coerceIn(0L, maxOf(0L, max))
    }

    /** Brightness after a vertical swipe; a full-height swipe goes from darkest to brightest. */
    fun brightness(current: Float, fractionOfHeightUp: Float): Float =
        (current + fractionOfHeightUp).coerceIn(0.01f, 1f)

    /**
     * Volume as one number: 0..1 is the phone's media volume, 1..[maxBoost] is extra loudness
     * that VLC adds on top (MX Player style volume boost). A full-height swipe covers 0..1.
     */
    fun volume(current: Float, fractionOfHeightUp: Float, maxBoost: Float): Float =
        (current + fractionOfHeightUp).coerceIn(0f, maxBoost)

    /** Phone volume step (0..maxIndex) for a combined volume level. */
    fun systemVolumeIndex(level: Float, maxIndex: Int): Int =
        (level.coerceIn(0f, 1f) * maxIndex).roundToInt().coerceIn(0, maxIndex)

    /** VLC's own volume (100 = normal, up to 200) for a combined volume level. */
    fun vlcVolume(level: Float): Int =
        if (level <= 1f) 100 else (100 + ((level - 1f) * 100)).roundToInt().coerceAtMost(200)

    /** Text for the volume bubble. */
    fun volumeLabel(level: Float, maxIndex: Int): String =
        if (level > 1.001f) "Boost ${vlcVolume(level)}%" else "Volume ${systemVolumeIndex(level, maxIndex)}"

    const val MIN_ZOOM = 0.5f
    const val MAX_ZOOM = 5f

    fun zoom(current: Float, change: Float): Float = (current * change).coerceIn(MIN_ZOOM, MAX_ZOOM)

    /** Keeps a zoomed picture covering the screen: you can move it only as far as its extra size allows. */
    fun clampPan(panX: Float, panY: Float, zoom: Float, width: Float, height: Float): Pair<Float, Float> {
        if (zoom <= 1f) return 0f to 0f
        val maxX = (zoom - 1f) * width / 2f
        val maxY = (zoom - 1f) * height / 2f
        return panX.coerceIn(-maxX, maxX) to panY.coerceIn(-maxY, maxY)
    }

    /** Snaps a zoom close to 100% back to exactly 100%. */
    fun snapZoom(zoom: Float): Float = if (abs(zoom - 1f) < 0.06f) 1f else zoom

    /** Where a tap landed: -1 left third, 0 middle, 1 right third. */
    fun tapZone(fractionOfWidth: Float): Int = when {
        fractionOfWidth < 0.35f -> -1
        fractionOfWidth > 0.65f -> 1
        else -> 0
    }
}
