package com.bookshelf.videoplayer.core

object PipMath {
    // Android refuses picture-in-picture shapes outside 1:2.39 .. 2.39:1.
    private const val MAX_RATIO = 2.39

    /** A width:height pair that Android accepts for the picture-in-picture window. */
    fun aspect(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        val r = width.toDouble() / height
        return when {
            r > MAX_RATIO -> 239 to 100
            r < 1 / MAX_RATIO -> 100 to 239
            else -> width to height
        }
    }

    /** Display width once non-square pixels are taken into account (some DVDs and old TV rips). */
    fun displayWidth(width: Int, sarNum: Int, sarDen: Int): Int =
        if (sarNum > 0 && sarDen > 0 && sarNum != sarDen) (width.toLong() * sarNum / sarDen).toInt() else width

    /** True when the video is wider than tall, so the player should turn to landscape. */
    fun isLandscape(width: Int, height: Int): Boolean = width <= 0 || height <= 0 || width >= height
}
