package com.bookshelf.reader.epub

import android.net.Uri
import android.text.Html
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/** Minimal, dependency-free EPUB 2/3 reader: container, OPF, spine, cover and table of contents. */
object EpubParser {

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
    )

    data class TocEntry(val title: String, val path: String, val fragment: String?, val depth: Int)

    fun readPackage(zip: ZipFile): EpubPackage {
        val opfPath = zip.getEntry("META-INF/container.xml")
            ?.let { e -> zip.getInputStream(e).use { runCatching { parseContainer(it) }.getOrNull() } }
            ?: zip.entries().asSequence().map { it.name }.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
            ?: throw IOException("Not a valid EPUB (no package file)")
        val opfEntry = zip.getEntry(opfPath) ?: throw IOException("Missing $opfPath")
        return zip.getInputStream(opfEntry).use { parseOpf(it, opfPath) }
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
        val manifest = mutableListOf<ManifestItem>()
        val spineIds = mutableListOf<String>()

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "metadata" -> inMetadata = true
                    "title" -> if (inMetadata && title == null) title = safeText(p)
                    "creator" -> if (inMetadata && author == null) author = safeText(p)
                    "meta" -> if (p.getAttributeValue(null, "name") == "cover") {
                        coverId = p.getAttributeValue(null, "content")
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
                    "itemref" -> p.getAttributeValue(null, "idref")?.let { spineIds.add(it) }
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
        pkg.coverPath?.let { path -> zip.getEntry(path)?.let { e -> zip.getInputStream(e).use { it.readBytes() } } }

    /** Unpacks the book so the WebView can load chapters, images and stylesheets directly. */
    fun extract(epub: File, dest: File) {
        dest.mkdirs()
        val root = dest.canonicalPath + File.separator
        ZipFile(epub).use { zip ->
            for (entry in zip.entries()) {
                val out = File(dest, entry.name)
                if (!out.canonicalPath.startsWith(root)) continue // zip-slip guard
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                }
            }
        }
        File(dest, ".complete").writeText("1")
    }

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
