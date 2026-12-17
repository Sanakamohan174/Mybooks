package com.bookshelf.reader.epub

import android.net.Uri
import android.text.Html
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** Minimal, dependency-free EPUB 2/3 reader: container, OPF, spine, cover and table of contents. */
object EpubParser {

    /** Thrown when the phone runs out of storage, so the user sees that instead of a zip error. */
    class NotEnoughSpaceException(message: String) : IOException(message)

    private const val MB = 1024L * 1024L
    private const val MAX_COVER_BYTES = 32L * MB

    /** True if [e] (or anything it wraps) is the system's "no space left on device" error. */
    fun isOutOfSpace(e: Throwable?): Boolean {
        var t = e
        while (t != null) {
            if (t is NotEnoughSpaceException) return true
            val m = t.message ?: ""
            if ("ENOSPC" in m || "No space left" in m) return true
            t = t.cause
        }
        return false
    }

    fun notEnoughSpace(neededBytes: Long, freeBytes: Long, what: String) = NotEnoughSpaceException(
        "Not enough free storage to $what. It needs about ${neededBytes / MB + 1} MB and ${freeBytes / MB} MB is free."
    )

    data class ManifestItem(val id: String, val path: String, val mediaType: String, val properties: String)

    data class EpubPackage(
        val opfPath: String,
        val title: String?,
        val author: String?,
        val manifest: List<ManifestItem>,
        /** Full paths (inside the zip) of the reading-order documents. */
        val spine: List<String>,
        val coverPath: String?,
        val ncxPath: String?,
        val navPath: String?,
        /** The book's global rendition:layout ("reflowable" or "pre-paginated"). */
        val layout: String = LAYOUT_REFLOWABLE,
        /** Spine paths laid out as fixed pages (pre-paginated) rather than reflowed text. */
        val fixedPages: Set<String> = emptySet(),
    )

    const val LAYOUT_REFLOWABLE = "reflowable"
    const val LAYOUT_FIXED = "pre-paginated"

    /**
     * True if a spine item is a fixed-layout page. [globalLayout] is the package's rendition:layout;
     * [itemProperties] is the itemref's properties attribute, which can override it either way.
     */
    fun isPrePaginated(globalLayout: String?, itemProperties: String?): Boolean {
        val props = itemProperties.orEmpty().split(' ', '\t', '\n').filter { it.isNotEmpty() }
        if ("rendition:layout-pre-paginated" in props) return true
        if ("rendition:layout-reflowable" in props) return false
        return globalLayout?.trim()?.equals(LAYOUT_FIXED, ignoreCase = true) == true
    }

    /** Apple's display-options file marks older fixed-layout books that don't use rendition:layout. */
    fun appleFixedLayout(displayOptionsXml: String?): Boolean =
        displayOptionsXml != null &&
            Regex("""name\s*=\s*["']fixed-layout["'][^>]*>\s*true""", RegexOption.IGNORE_CASE).containsMatchIn(displayOptionsXml)

    data class TocEntry(val title: String, val path: String, val fragment: String?, val depth: Int)

    fun readPackage(zip: ZipFile): EpubPackage {
        val opfPath = zip.getEntry("META-INF/container.xml")
            ?.let { e -> zip.getInputStream(e).use { runCatching { parseContainer(it) }.getOrNull() } }
            ?.takeIf { zip.getEntry(it) != null }
            ?: zip.entries().asSequence().map { it.name }.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
            ?: throw IOException("Not a valid EPUB (no package file)")
        val opfEntry = zip.getEntry(opfPath) ?: throw IOException("Missing $opfPath")
        return zip.getInputStream(opfEntry).use { parseOpf(it, opfPath) }
    }

    /** Reads the package from an extracted book folder, so a damaged zip entry elsewhere can't break it. */
    fun readPackage(root: File): EpubPackage {
        val opfPath = File(root, "META-INF/container.xml").takeIf { it.isFile }
            ?.let { f -> runCatching { f.inputStream().use { parseContainer(it) } }.getOrNull() }
            ?.takeIf { File(root, it).isFile }
            ?: root.walkTopDown()
                .firstOrNull { it.isFile && it.name.endsWith(".opf", ignoreCase = true) }
                ?.relativeTo(root)?.invariantSeparatorsPath
            ?: throw IOException("This EPUB's table of contents file is missing or damaged.")
        val pkg = try {
            File(root, opfPath).inputStream().use { parseOpf(it, opfPath) }
        } catch (e: Exception) {
            throw IOException("This EPUB's table of contents file is damaged.", e)
        }
        if (pkg.layout != LAYOUT_REFLOWABLE || pkg.fixedPages.isNotEmpty()) return pkg
        val apple = File(root, "META-INF/com.apple.ibooks.display-options.xml").takeIf { it.isFile && it.length() < 1_000_000 }
            ?.let { runCatching { it.readText() }.getOrNull() }
        return if (appleFixedLayout(apple)) pkg.copy(layout = LAYOUT_FIXED, fixedPages = pkg.spine.toSet()) else pkg
    }

    /**
     * Title, author and cover for import. Tries ZipFile first, then a streaming read that ignores the
     * central directory, so books that Android's strict ZipFile rejects still import with their metadata.
     * Throws only when neither way can read the package file.
     */
    fun readMetadata(epub: File): Pair<EpubPackage, ByteArray?> {
        val viaZip = runCatching {
            ZipFile(epub).use { zip ->
                val pkg = readPackage(zip)
                pkg to runCatching { readCover(zip, pkg) }.getOrNull()
            }
        }.getOrNull()
        if (viaZip != null) return viaZip

        val small = streamRead(epub, 16L * MB) { it == "META-INF/container.xml" || it.endsWith(".opf", ignoreCase = true) }
        val opfPath = small["META-INF/container.xml"]
            ?.let { bytes -> runCatching { bytes.inputStream().use { parseContainer(it) } }.getOrNull() }
            ?.takeIf { it in small }
            ?: small.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
            ?: throw IOException("This EPUB is damaged: its table of contents file can't be read.")
        val pkg = small.getValue(opfPath).inputStream().use { parseOpf(it, opfPath) }
        val cover = pkg.coverPath?.let { path -> streamRead(epub, MAX_COVER_BYTES) { it == path }[path] }
        return pkg to cover
    }

    /** Reads matching entries by streaming the local headers. Entries that fail to inflate are left out. */
    private fun streamRead(epub: File, maxBytes: Long, want: (String) -> Boolean): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>()
        forEachStreamEntry(epub, want) { name, input ->
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                total += n
                if (total > maxBytes) return@forEachStreamEntry false // too big to hold in memory; leave it out
                buf.write(chunk, 0, n)
            }
            result[name] = buf.toByteArray()
            true
        }
        return result
    }

    /**
     * Walks the zip with ZipInputStream, which inflates each entry until the deflate stream ends instead of
     * trusting the sizes in the central directory. [handle] reads one entry; if it throws, that entry is skipped.
     * A damaged entry is skipped; reading stops only when the stream can't find the next entry.
     */
    private fun forEachStreamEntry(epub: File, want: (String) -> Boolean, handle: (String, InputStream) -> Boolean) {
        try {
            ZipInputStream(epub.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = try {
                        zis.nextEntry
                    } catch (e: Exception) {
                        null
                    } ?: break
                    if (entry.isDirectory || !want(entry.name)) continue
                    try {
                        handle(entry.name, zis)
                    } catch (e: Exception) {
                        if (isOutOfSpace(e)) throw e
                        // Damaged entry: skip it and try the next one.
                    }
                }
            }
        } catch (e: Exception) {
            if (isOutOfSpace(e)) throw e
            // Can't read the file as a stream at all; the caller decides what's missing.
        }
    }

    private fun newParser(input: InputStream): XmlPullParser =
        Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(input, null)
        }

    private fun parseContainer(input: InputStream): String? {
        val p = newParser(input)
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "rootfile") {
                val path = p.getAttributeValue(null, "full-path")
                if (!path.isNullOrBlank()) return path
            }
        }
        return null
    }

    private fun safeText(p: XmlPullParser): String? =
        try {
            p.nextText().trim().ifEmpty { null }
        } catch (e: Exception) {
            null
        }

    private fun parseOpf(input: InputStream, opfPath: String): EpubPackage {
        val base = opfPath.substringBeforeLast('/', "")
        val p = newParser(input)
        var title: String? = null
        var author: String? = null
        var coverId: String? = null
        var tocId: String? = null
        var inMetadata = false
        var layout: String? = null
        val manifest = mutableListOf<ManifestItem>()
        val spineIds = mutableListOf<String>()
        val spineProps = mutableListOf<String>()

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "metadata" -> inMetadata = true
                    "title" -> if (inMetadata && title == null) title = safeText(p)
                    "creator" -> if (inMetadata && author == null) author = safeText(p)
                    "meta" -> when {
                        p.getAttributeValue(null, "name") == "cover" -> coverId = p.getAttributeValue(null, "content")
                        // EPUB 3: <meta property="rendition:layout">pre-paginated</meta>
                        p.getAttributeValue(null, "property") == "rendition:layout" && p.getAttributeValue(null, "refines") == null ->
                            layout = safeText(p)?.trim()
                        // Older Kindle/EPUB 2 books: <meta name="fixed-layout" content="true"/>
                        p.getAttributeValue(null, "name").equals("fixed-layout", true) &&
                            p.getAttributeValue(null, "content").equals("true", true) && layout == null ->
                            layout = LAYOUT_FIXED
                    }
                    "item" -> {
                        val href = p.getAttributeValue(null, "href")
                        if (href != null) {
                            manifest.add(
                                ManifestItem(
                                    id = p.getAttributeValue(null, "id") ?: "",
                                    path = resolvePath(base, href),
                                    mediaType = p.getAttributeValue(null, "media-type") ?: "",
                                    properties = p.getAttributeValue(null, "properties") ?: "",
                                )
                            )
                        }
                    }
                    "spine" -> tocId = p.getAttributeValue(null, "toc")
                    "itemref" -> p.getAttributeValue(null, "idref")?.let {
                        spineIds.add(it)
                        spineProps.add(p.getAttributeValue(null, "properties") ?: "")
                    }
                }
                XmlPullParser.END_TAG -> if (p.name == "metadata") inMetadata = false
            }
        }

        val byId = manifest.associateBy { it.id }
        val cover = manifest.firstOrNull { "cover-image" in it.properties.split(' ') }
            ?: coverId?.let { byId[it] }?.takeIf { it.mediaType.startsWith("image") }
            ?: manifest.firstOrNull {
                it.mediaType.startsWith("image") &&
                    (it.id.contains("cover", true) || it.path.substringAfterLast('/').contains("cover", true))
            }
        return EpubPackage(
            opfPath = opfPath,
            title = title,
            author = author,
            manifest = manifest,
            spine = spineIds.mapNotNull { byId[it]?.path },
            layout = layout?.lowercase() ?: LAYOUT_REFLOWABLE,
            fixedPages = spineIds.indices.mapNotNull { i ->
                byId[spineIds[i]]?.path?.takeIf { isPrePaginated(layout, spineProps[i]) }
            }.toSet(),
            coverPath = cover?.path,
            ncxPath = tocId?.let { byId[it]?.path }
                ?: manifest.firstOrNull { it.mediaType == "application/x-dtbncx+xml" }?.path,
            navPath = manifest.firstOrNull { "nav" in it.properties.split(' ') }?.path,
        )
    }

    /** Resolves an href relative to a directory inside the zip, decoding %XX escapes. */
    fun resolvePath(baseDir: String, href: String): String {
        val clean = Uri.decode(href.substringBefore('#'))
        val combined = when {
            clean.startsWith("/") -> clean.drop(1)
            baseDir.isEmpty() -> clean
            else -> "$baseDir/$clean"
        }
        val parts = mutableListOf<String>()
        for (seg in combined.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    fun readCover(zip: ZipFile, pkg: EpubPackage): ByteArray? =
        pkg.coverPath?.let { path ->
            zip.getEntry(path)?.takeIf { it.size <= MAX_COVER_BYTES }
                ?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
        }

    /**
     * Unpacks the book so the WebView can load chapters, images and stylesheets directly.
     * A damaged entry (often a font or picture) is skipped instead of failing the whole book.
     * Anything ZipFile couldn't read is retried with a streaming read.
     */
    fun extract(epub: File, dest: File) {
        dest.mkdirs()
        val root = dest.canonicalPath + File.separator
        fun target(name: String): File? = File(dest, name).takeIf { it.canonicalPath.startsWith(root) } // zip-slip guard

        var needStream = false
        val names = LinkedHashSet<String>() // every file entry the zip lists, for the skipped-entries report
        val partial = LinkedHashSet<String>() // chapters kept although they couldn't be read to the end
        try {
            ZipFile(epub).use { zip ->
                // The unpacked book needs about the sum of the entry sizes; check before writing anything.
                val needed = zip.entries().asSequence().sumOf { if (it.size > 0) it.size else 0L } + 20 * MB
                val free = dest.usableSpace
                if (free in 1 until needed) throw notEnoughSpace(needed, free, "open this book")
                for (entry in zip.entries()) {
                    val out = target(entry.name) ?: continue
                    if (entry.isDirectory) {
                        out.mkdirs()
                        continue
                    }
                    names += entry.name
                    try {
                        out.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                    } catch (e: Exception) {
                        out.delete()
                        if (isOutOfSpace(e)) throw e
                        needStream = true
                    }
                }
            }
        } catch (e: Exception) {
            if (isOutOfSpace(e)) {
                dest.deleteRecursively()
                throw if (e is NotEnoughSpaceException) e else notEnoughSpace(epub.length(), dest.usableSpace, "open this book")
            }
            // ZipFile couldn't open the file or list its entries; read everything by streaming instead.
            needStream = true
        }

        if (needStream) try {
            forEachStreamEntry(epub, { name -> names += name; target(name)?.isFile == false }) { name, input ->
                val out = target(name) ?: return@forEachStreamEntry false
                out.parentFile?.mkdirs()
                try {
                    out.outputStream().use { input.copyTo(it) }
                    true
                } catch (e: Exception) {
                    // Keep what was readable of a chapter; drop partial pictures, fonts and the like.
                    if (isOutOfSpace(e) || !(isTextDocument(name) && out.length() > 0)) out.delete() else partial += name
                    throw e
                }
            }
        } catch (e: Exception) {
            dest.deleteRecursively()
            throw if (e is NotEnoughSpaceException) e else notEnoughSpace(epub.length(), dest.usableSpace, "open this book")
        }
        // Record what couldn't be unpacked, for the reader's debug info.
        val skipped = names.filter { target(it)?.isFile != true }
        runCatching {
            File(dest, SKIPPED_FILE).writeText(
                buildString {
                    skipped.forEach { append("skipped\t").append(it).append('\n') }
                    partial.forEach { append("partial\t").append(it).append('\n') }
                    append("entries\t").append(names.size).append('\n')
                    append("streamed\t").append(needStream).append('\n')
                }
            )
        }
        File(dest, ".complete").writeText(EXTRACT_VERSION)
    }

    /** Written by [extract]; a book unpacked by an older version is unpacked again. */
    const val EXTRACT_VERSION = "3"
    const val SKIPPED_FILE = ".skipped"

    private fun isTextDocument(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in setOf("xhtml", "html", "htm")

    fun readToc(root: File, pkg: EpubPackage): List<TocEntry> {
        pkg.navPath?.let { nav ->
            val entries = runCatching { parseNav(File(root, nav).readText(), nav.substringBeforeLast('/', "")) }
                .getOrDefault(emptyList())
            if (entries.isNotEmpty()) return entries
        }
        pkg.ncxPath?.let { ncx ->
            val entries = runCatching {
                File(root, ncx).inputStream().use { parseNcx(it, ncx.substringBeforeLast('/', "")) }
            }.getOrDefault(emptyList())
            if (entries.isNotEmpty()) return entries
        }
        return emptyList()
    }

    private fun cleanTitle(html: String): String =
        Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    private fun parseNav(text: String, base: String): List<TocEntry> {
        val opts = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        val block = Regex("""<nav\b[^>]*type\s*=\s*["'][^"']*\btoc\b[^"']*["'][^>]*>(.*?)</nav>""", opts)
            .find(text)?.groupValues?.get(1)
            ?: Regex("""<nav\b[^>]*>(.*?)</nav>""", opts).find(text)?.groupValues?.get(1)
            ?: return emptyList()
        val token = Regex("""<(/?)ol\b[^>]*>|<a\b[^>]*?href\s*=\s*["']([^"']*)["'][^>]*>(.*?)</a>""", opts)
        var depth = 0
        val result = mutableListOf<TocEntry>()
        for (m in token.findAll(block)) {
            val whole = m.value
            when {
                whole.startsWith("</", ignoreCase = true) -> depth = (depth - 1).coerceAtLeast(0)
                whole.startsWith("<ol", ignoreCase = true) -> depth++
                else -> {
                    val href = m.groupValues[2]
                    val title = cleanTitle(m.groupValues[3])
                    if (href.isNotBlank() && title.isNotBlank()) {
                        result.add(
                            TocEntry(
                                title = title,
                                path = resolvePath(base, href),
                                fragment = href.substringAfter('#', "").ifEmpty { null },
                                depth = (depth - 1).coerceAtLeast(0),
                            )
                        )
                    }
                }
            }
        }
        return result
    }

    private fun parseNcx(input: InputStream, base: String): List<TocEntry> {
        val p = newParser(input)
        var depth = 0
        var pendingTitle: String? = null
        val result = mutableListOf<TocEntry>()
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "navPoint" -> {
                        depth++
                        pendingTitle = null
                    }
                    "text" -> if (depth > 0 && pendingTitle == null) pendingTitle = safeText(p)
                    "content" -> {
                        val src = p.getAttributeValue(null, "src")
                        if (src != null && depth > 0) {
                            result.add(
                                TocEntry(
                                    title = pendingTitle ?: "Section ${result.size + 1}",
                                    path = resolvePath(base, src),
                                    fragment = src.substringAfter('#', "").ifEmpty { null },
                                    depth = depth - 1,
                                )
                            )
                        }
                    }
                }
                XmlPullParser.END_TAG -> if (p.name == "navPoint") depth--
            }
        }
        return result
    }
}
