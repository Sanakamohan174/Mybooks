package com.bookshelf.pdfsplitter.core

/** One output PDF: the 1-based source pages it holds, in order. */
data class OutputPart(val pages: List<Int>) {
    init {
        require(pages.isNotEmpty()) { "A part needs at least one page" }
    }

    /** Short page label such as "7", "1-5" or "1-3_5_9-10". */
    val label: String get() = SplitPlan.compactLabel(pages)
}

enum class SplitMode { EVERY_PAGE, RANGES, EVERY_N, PICK, BY_SIZE }

/** Limits for splitting by size: every file at most [maxBytes], and at most [maxPages] pages if set. */
data class SizeLimit(val maxBytes: Long, val maxPages: Int?)

sealed class SizeLimitResult {
    data class Ok(val limit: SizeLimit) : SizeLimitResult()
    data class Error(val message: String) : SizeLimitResult()
}

/** Either the parts to write, or a message saying what is wrong with the input. */
sealed class PlanResult {
    data class Ok(val parts: List<OutputPart>) : PlanResult()
    data class Error(val message: String) : PlanResult()
}

/**
 * Works out which pages go into which output file. Pure Kotlin, no Android or PDF code,
 * so every rule here is unit tested.
 */
object SplitPlan {

    /** One file per page. */
    fun everyPage(pageCount: Int): PlanResult {
        if (pageCount < 1) return PlanResult.Error("This PDF has no pages.")
        return PlanResult.Ok((1..pageCount).map { OutputPart(listOf(it)) })
    }

    /** Files of [chunk] pages each; the last one holds whatever is left. */
    fun everyN(pageCount: Int, chunk: Int?): PlanResult {
        if (pageCount < 1) return PlanResult.Error("This PDF has no pages.")
        if (chunk == null || chunk < 1) return PlanResult.Error("Type how many pages each file should have.")
        if (chunk >= pageCount) return PlanResult.Error("The PDF only has $pageCount pages, so that would make just one file.")
        return PlanResult.Ok((1..pageCount).chunked(chunk).map { OutputPart(it) })
    }

    /**
     * Each comma-separated item becomes its own file: "1-5, 6-10, 11-" makes three files.
     * "8-" runs to the last page, "-3" starts at page 1, and a single number is a one-page file.
     */
    fun ranges(pageCount: Int, text: String): PlanResult {
        if (pageCount < 1) return PlanResult.Error("This PDF has no pages.")
        val items = splitItems(text)
        if (items.isEmpty()) return PlanResult.Error("Type the page ranges, for example 1-5, 6-10.")
        val parts = mutableListOf<OutputPart>()
        for (item in items) {
            val range = when (val r = parseItem(item, pageCount)) {
                is ItemResult.Ok -> r.range
                is ItemResult.Error -> return PlanResult.Error(r.message)
            }
            parts += OutputPart(range.toList())
        }
        return PlanResult.Ok(parts)
    }

    /**
     * Picked pages, typed as "1, 3, 5-7" or chosen on the page grid. [oneFile] puts them all in
     * one PDF in the order given; otherwise each picked page becomes its own file.
     * Pages picked twice are kept once.
     */
    fun pick(pageCount: Int, pages: List<Int>, oneFile: Boolean): PlanResult {
        if (pageCount < 1) return PlanResult.Error("This PDF has no pages.")
        val clean = pages.distinct()
        if (clean.isEmpty()) return PlanResult.Error("Pick at least one page.")
        clean.firstOrNull { it < 1 || it > pageCount }?.let {
            return PlanResult.Error("Page $it doesn't exist. This PDF has pages 1 to $pageCount.")
        }
        return if (oneFile) PlanResult.Ok(listOf(OutputPart(clean)))
        else PlanResult.Ok(clean.map { OutputPart(listOf(it)) })
    }

    /** Parses "1, 3, 5-7" into [1, 3, 5, 6, 7] (typed order kept, repeats dropped). */
    fun parsePageList(text: String, pageCount: Int): Pair<List<Int>?, String?> {
        val items = splitItems(text)
        if (items.isEmpty()) return null to "Type the pages, for example 1, 3, 5-7."
        val out = LinkedHashSet<Int>()
        for (item in items) {
            when (val r = parseItem(item, pageCount)) {
                is ItemResult.Ok -> out.addAll(r.range)
                is ItemResult.Error -> return null to r.message
            }
        }
        return out.toList() to null
    }

    /** "1,2,3,5,7,8" -> "1-3_5_7-8". Long labels are cut so file names stay short. */
    fun compactLabel(pages: List<Int>, maxLength: Int = 40): String {
        val runs = mutableListOf<String>()
        var i = 0
        while (i < pages.size) {
            var j = i
            while (j + 1 < pages.size && pages[j + 1] == pages[j] + 1) j++
            runs += if (j == i) "${pages[i]}" else "${pages[i]}-${pages[j]}"
            i = j + 1
        }
        val full = runs.joinToString("_")
        if (full.length <= maxLength) return full
        val cut = StringBuilder()
        for (run in runs) {
            val next = if (cut.isEmpty()) run else "_$run"
            if (cut.length + next.length > maxLength - 4) break
            cut.append(next)
        }
        return "${cut}_etc"
    }

    /** "My Book (final).pdf" -> "My Book (final)". Characters that break file names become "_". */
    fun baseName(displayName: String?): String {
        val name = (displayName ?: "").trim().let {
            if (it.lowercase().endsWith(".pdf")) it.dropLast(4) else it
        }
        val safe = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
        return safe.take(80).ifBlank { "document" }
    }

    /** "Report" + part with pages 1-5 -> "Report_p1-5.pdf". */
    fun fileName(base: String, part: OutputPart): String = "${base}_p${part.label}.pdf"

    /** "1–5, 6–10 and 2 more" style summary of parts, for the preview line. */
    fun describe(parts: List<OutputPart>, show: Int = 3): String {
        val labels = parts.take(show).map { it.label.replace("_", ", ").replace("-", "–") }
        val rest = parts.size - labels.size
        return labels.joinToString("; ") + if (rest > 0) " and $rest more" else ""
    }

    private fun splitItems(text: String): List<String> =
        text.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    private sealed class ItemResult {
        data class Ok(val range: IntRange) : ItemResult()
        data class Error(val message: String) : ItemResult()
    }

    private val dash = Regex("\\s*[-–—]\\s*")

    private fun parseItem(raw: String, pageCount: Int): ItemResult {
        val item = raw.replace(" ", "")
        val pieces = item.split(dash)
        val (start, end) = when (pieces.size) {
            1 -> {
                val n = pieces[0].toIntOrNull() ?: return ItemResult.Error("\"$raw\" isn't a page number.")
                n to n
            }
            2 -> {
                val s = if (pieces[0].isEmpty()) 1 else pieces[0].toIntOrNull()
                val e = if (pieces[1].isEmpty()) pageCount else pieces[1].toIntOrNull()
                if (s == null || e == null || (pieces[0].isEmpty() && pieces[1].isEmpty())) {
                    return ItemResult.Error("\"$raw\" isn't a page range. Use something like 1-5.")
                }
                s to e
            }
            else -> return ItemResult.Error("\"$raw\" isn't a page range. Use something like 1-5.")
        }
        if (start < 1) return ItemResult.Error("Pages start at 1, so \"$raw\" doesn't work.")
        if (start > pageCount || end > pageCount) {
            return ItemResult.Error("\"$raw\" goes past the last page. This PDF has $pageCount pages.")
        }
        if (start > end) return ItemResult.Error("\"$raw\" runs backwards. Write it as $end-$start.")
        return ItemResult.Ok(start..end)
    }

    /** 1 MB here is 1,000,000 bytes, the same unit Android's file manager shows. */
    const val MB = 1_000_000L

    /**
     * Reads the size limit typed as megabytes ("5", "4.5" or "4,5") and the optional page limit.
     */
    fun sizeLimit(pageCount: Int, mbText: String, pagesText: String): SizeLimitResult {
        if (pageCount < 1) return SizeLimitResult.Error("This PDF has no pages.")
        val mbRaw = mbText.trim().replace(',', '.')
        if (mbRaw.isEmpty()) return SizeLimitResult.Error("Type the largest size each file can be, in MB.")
        val mb = mbRaw.toDoubleOrNull()
            ?: return SizeLimitResult.Error("\"${mbText.trim()}\" isn't a size. Type a number of MB, for example 5 or 2.5.")
        if (mb < 0.1) return SizeLimitResult.Error("The size limit has to be at least 0.1 MB.")
        if (mb > 100_000) return SizeLimitResult.Error("That size limit is too big.")
        val pagesRaw = pagesText.trim()
        val maxPages = if (pagesRaw.isEmpty()) null else {
            val n = pagesRaw.toIntOrNull()
                ?: return SizeLimitResult.Error("\"$pagesRaw\" isn't a page count. Leave it empty for no page limit.")
            if (n < 1) return SizeLimitResult.Error("Each file needs at least 1 page.")
            n
        }
        return SizeLimitResult.Ok(SizeLimit((mb * MB).toLong(), maxPages))
    }

    /** "5 MB", "2.5 MB". */
    fun mbText(bytes: Long): String {
        val mb = bytes.toDouble() / MB
        val rounded = Math.round(mb * 100) / 100.0
        val text = if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
        return "$text MB"
    }

    /** "Each file up to 5 MB and 20 pages". */
    fun describe(limit: SizeLimit): String =
        "Each file up to ${mbText(limit.maxBytes)}" +
            (limit.maxPages?.let { " and $it ${if (it == 1) "page" else "pages"}" } ?: "")
}
