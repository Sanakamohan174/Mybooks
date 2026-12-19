package com.bookshelf.videoplayer.core

import kotlin.math.abs

object TimeFormat {
    /** 65_000 -> "1:05", 3_725_000 -> "1:02:05". Negative or unknown -> "0:00". */
    fun clock(ms: Long): String {
        if (ms <= 0) return "0:00"
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** Signed jump for the seek bubble: +35000 -> "+0:35", -5000 -> "-0:05". */
    fun signed(ms: Long): String = (if (ms < 0) "-" else "+") + clock(abs(ms))
}
