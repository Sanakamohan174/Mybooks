package com.bookshelf.videoplayer.core

/**
 * Where you stopped in a video. Stored as one line of text per video so it survives app updates.
 * positionMs = -1 means you watched it to the end.
 */
data class ResumeEntry(
    val positionMs: Long,
    val lengthMs: Long,
    val lastPlayedMs: Long,
    val title: String,
    val uri: String,
    val path: String?,
    val isPrivate: Boolean,
) {
    val finished: Boolean get() = positionMs < 0

    /** 0..1 for the progress bar under a thumbnail. */
    val progress: Float
        get() = when {
            finished -> 1f
            lengthMs <= 0 -> 0f
            else -> (positionMs.toFloat() / lengthMs).coerceIn(0f, 1f)
        }

    fun encode(): String {
        // Private videos keep only the position, so their names never sit in the history file.
        val t = if (isPrivate) "" else title
        val u = if (isPrivate) "" else uri
        val p = if (isPrivate) "" else (path ?: "")
        return listOf(positionMs, lengthMs, lastPlayedMs, if (isPrivate) 1 else 0, esc(t), esc(u), esc(p)).joinToString(SEP)
    }

    companion object {
        private const val SEP = "\u001F"

        /** Positions closer than this to the start or the end are not worth resuming. */
        const val MIN_RESUME_MS = 5_000L
        const val END_MARGIN_MS = 8_000L

        fun decode(text: String?): ResumeEntry? {
            if (text.isNullOrEmpty()) return null
            val parts = text.split(SEP)
            if (parts.size < 7) return null
            return try {
                ResumeEntry(
                    positionMs = parts[0].toLong(),
                    lengthMs = parts[1].toLong(),
                    lastPlayedMs = parts[2].toLong(),
                    isPrivate = parts[3] == "1",
                    title = unesc(parts[4]),
                    uri = unesc(parts[5]),
                    path = unesc(parts[6]).ifEmpty { null },
                )
            } catch (e: NumberFormatException) {
                null
            }
        }

        /** The position to save when playback stops at [timeMs]. */
        fun positionToSave(timeMs: Long, lengthMs: Long, ended: Boolean): Long = when {
            ended -> -1L
            lengthMs > 0 && timeMs >= lengthMs - END_MARGIN_MS -> -1L
            timeMs < MIN_RESUME_MS -> 0L
            else -> timeMs
        }

        /** Where to start when you open a video again. */
        fun startPosition(entry: ResumeEntry?): Long =
            if (entry == null || entry.finished || entry.positionMs < MIN_RESUME_MS) 0L else entry.positionMs

        private fun esc(s: String) = s.replace(SEP, " ")
        private fun unesc(s: String) = s
    }
}
