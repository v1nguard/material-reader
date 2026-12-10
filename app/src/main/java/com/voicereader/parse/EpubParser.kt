package com.voicereader.parse

import com.voicereader.data.BookFormat
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.net.URLDecoder
import java.util.zip.ZipFile

object EpubParser {

    private data class OpfItem(val id: String, val href: String, val mediaType: String, val properties: Set<String>)
    private data class Opf(
        val title: String?,
        val author: String?,
        val coverId: String?,
        val manifest: Map<String, OpfItem>,
        val spine: List<String>,
        val spineTocId: String? = null
    )

    /** One entry of a table of contents (NCX navPoint or EPUB3 nav link). */
    private data class TocEntry(val title: String, val path: String, val anchor: String?)

    /** One parsed XHTML file: text plus every id/name anchor it declares. */
    internal data class XhtmlContent(
        val title: String?,
        val paragraphs: List<String>,
        /** element id (or legacy `<a name>`) -> paragraph index it points at */
        val anchors: Map<String, Int>
    )

    private const val EPUB_OPS_NS = "http://www.idpf.org/2007/ops"
    private const val XML_ID_NS = "http://www.w3.org/XML/1998/namespace"

    private val blockTags = setOf(
        "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote",
        "pre", "tr", "section", "article", "figure", "figcaption", "dt", "dd",
        "td", "th", "caption", "summary", "details", "nav"
    )
    private val headingTags = setOf("h1", "h2", "h3", "h4", "h5", "h6")

    fun parse(file: File): ParsedBook {
        ZipFile(file).use { zip ->
            val container = readEntry(zip, "META-INF/container.xml")
                ?: throw IllegalStateException("Not a valid EPUB (no container.xml)")
            val opfPath = parseContainer(container)
                ?: throw IllegalStateException("Not a valid EPUB (no OPF reference)")
            val opfBytes = readEntry(zip, opfPath)
                ?: throw IllegalStateException("Not a valid EPUB (OPF missing)")
            val opf = parseOpf(opfBytes)

            val opfDir = opfPath.substringBeforeLast('/', "")
            val coverItem = opf.coverId?.let { opf.manifest[it] }
                ?: opf.manifest.values.find { "cover-image" in it.properties }
            val coverBytes = coverItem?.let { readEntry(zip, resolve(opfDir, it.href)) }

            // --- table of contents (NCX or EPUB3 nav) ---
            // The TOC gives chapters their real titles AND tells us where a
            // file that holds several entries has to be cut. Without that cut
            // every entry would point at the whole file: reading one chapter
            // would repeat the text of all the others.
            val tocByFile = loadToc(zip, opf, opfDir)

            val chapters = mutableListOf<Chapter>()
            for (idref in opf.spine) {
                val item = opf.manifest[idref] ?: continue
                if ("nav" in item.properties) continue
                val mt = item.mediaType
                if (!mt.contains("html") && !mt.contains("xml")) continue
                val path = resolve(opfDir, item.href)
                val bytes = readEntry(zip, path) ?: continue
                val content = parseXhtml(bytes.inputStream())
                if (content.paragraphs.isEmpty()) continue
                addChapters(chapters, content, tocByFile[path])
            }
            if (chapters.isEmpty()) throw IllegalStateException("No readable content in EPUB")

            return ParsedBook(
                title = opf.title ?: file.nameWithoutExtension,
                author = opf.author,
                format = BookFormat.EPUB,
                chapters = chapters,
                cover = coverBytes
            )
        }
    }

    /**
     * Turns one parsed XHTML file into one or more chapters.
     *
     * When the table of contents points at several anchors inside this file,
     * the paragraph list is cut at exactly those indices, so every chapter
     * receives a strict, non-overlapping slice of the text: nothing is
     * duplicated for the extra entries and nothing between them is skipped.
     * Files without usable anchors keep the single-chapter behaviour.
     */
    private fun addChapters(
        chapters: MutableList<Chapter>,
        content: XhtmlContent,
        toc: List<TocEntry>?
    ) {
        val paragraphs = content.paragraphs

        // anchor index -> title of the TOC entry that points at it
        val markTitles = LinkedHashMap<Int, String>()
        for (e in toc ?: emptyList()) {
            val idx = if (e.anchor.isNullOrEmpty()) {
                0 // entry names the file itself -> its very beginning
            } else {
                content.anchors[e.anchor] ?: continue
            }
            if (idx !in 0 until paragraphs.size) continue
            if (!markTitles.containsKey(idx)) markTitles[idx] = e.title.trim()
        }

        // slicing bounds always include 0 so the head of the file survives
        val marks = markTitles.keys.sorted()
        val bounds = if (marks.isEmpty() || marks.first() > 0) listOf(0) + marks else marks
        val split = bounds.size > 1
        val heading = content.title?.takeIf { it.isNotBlank() }

        for (k in bounds.indices) {
            val from = bounds[k]
            val to = if (k + 1 < bounds.size) bounds[k + 1] else paragraphs.size
            if (to <= from) continue
            var slice = paragraphs.subList(from, to).toList()
            val markTitle = markTitles[bounds[k]]?.takeIf { it.isNotBlank() }
            val title = when {
                !split -> heading ?: "Chapter ${chapters.size + 1}"
                k == 0 -> heading ?: markTitle ?: "Chapter ${chapters.size + 1}"
                else -> markTitle ?: "Chapter ${chapters.size + 1}"
            }
            // the file's own heading doubles as the first paragraph — drop it
            if (k == 0 && heading != null && slice.firstOrNull() == heading) {
                slice = slice.drop(1)
            }
            if (slice.isEmpty()) continue
            chapters.add(Chapter(title, slice))
        }
    }

    /**
     * Loads the book's table of contents and groups it by the XHTML file the
     * entries point into. NCX and EPUB3 nav are both read; the finer one wins
     * because more anchors means a more accurate split. Any failure degrades
     * to an empty map, i.e. to one chapter per spine file.
     */
    private fun loadToc(zip: ZipFile, opf: Opf, opfDir: String): Map<String, List<TocEntry>> {
        val candidates = mutableListOf<Pair<String, List<TocEntry>>>()

        val ncxItem = opf.manifest[opf.spineTocId]
            ?: opf.manifest.values.find { it.mediaType.contains("dtbncx") }
        if (ncxItem != null) {
            val path = resolve(opfDir, ncxItem.href)
            readEntry(zip, path)?.let { bytes ->
                val entries = parseNcx(bytes)
                if (entries.isNotEmpty()) candidates.add(path to entries)
            }
        }

        val navItem = opf.manifest.values.find { "nav" in it.properties }
        if (navItem != null) {
            val path = resolve(opfDir, navItem.href)
            readEntry(zip, path)?.let { bytes ->
                val entries = parseNavDoc(bytes)
                if (entries.isNotEmpty()) candidates.add(path to entries)
            }
        }

        val best = candidates.maxByOrNull { it.second.size } ?: return emptyMap()
        // hrefs inside a TOC document are relative to that document
        val base = best.first.substringBeforeLast('/', "")
        val out = HashMap<String, MutableList<TocEntry>>()
        for (e in best.second) {
            val rawPath = e.path.substringBefore('#')
            if (rawPath.isBlank()) continue
            val anchor = e.path.substringAfter('#', "").takeIf { it.isNotEmpty() }
            out.getOrPut(resolve(base, e.path)) { mutableListOf() }
                .add(TocEntry(e.title, rawPath, anchor))
        }
        return out
    }

    /** Reads (title, href) pairs from an NCX navMap, in reading order. */
    private fun parseNcx(xml: ByteArray): List<TocEntry> {
        val out = mutableListOf<TocEntry>()
        runCatching {
            val parser = newPullParser()
            parser.setInput(xml.inputStream(), null)
            var title: String? = null
            var inLabel = 0
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name.lowercase()) {
                        "navlabel" -> inLabel++
                        // <navLabel><text> always precedes <content src>, so a
                        // parent entry is emitted before its children and the
                        // document's own reading order is preserved
                        "text" -> if (inLabel > 0) {
                            title = runCatching { parser.nextText() }.getOrNull()?.trim()
                        }
                        "content" -> {
                            val src = parser.getAttributeValue(null, "src")
                            if (!src.isNullOrBlank()) {
                                out.add(TocEntry(title ?: "", src, null))
                                title = null
                            }
                        }
                    }
                    XmlPullParser.END_TAG ->
                        if (parser.name.lowercase() == "navlabel" && inLabel > 0) inLabel--
                }
                event = parser.next()
            }
        }
        return out
    }

    /** Reads (title, href) pairs from an EPUB3 `<nav epub:type="toc">` list. */
    private fun parseNavDoc(xml: ByteArray): List<TocEntry> {
        val out = mutableListOf<TocEntry>()
        runCatching {
            val parser = newPullParser()
            parser.setInput(xml.inputStream(), null)
            var inToc = false
            var tocDepth = 0
            var href: String? = null
            var buf: StringBuilder? = null
            var linkDepth = 0
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name.lowercase()
                        val cur = href
                        when {
                            cur != null -> linkDepth++
                            name == "nav" -> {
                                val type = parser.getAttributeValue(EPUB_OPS_NS, "type")
                                    ?: parser.getAttributeValue(null, "type")
                                val accept = type == null ||
                                    type.split(Regex("\\s+")).contains("toc")
                                if (accept && !inToc) {
                                    inToc = true
                                    tocDepth = 1
                                } else if (inToc) {
                                    tocDepth++
                                }
                            }
                            name == "a" && inToc -> {
                                val h = parser.getAttributeValue(null, "href")
                                if (!h.isNullOrBlank()) {
                                    href = h
                                    buf = StringBuilder()
                                    linkDepth = 1
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> if (href != null) buf?.append(parser.text)
                    XmlPullParser.END_TAG -> {
                        val cur = href
                        if (cur != null) {
                            linkDepth--
                            if (linkDepth <= 0) {
                                out.add(TocEntry(buf?.toString()?.trim() ?: "", cur, null))
                                href = null
                                buf = null
                            }
                        } else if (parser.name.lowercase() == "nav" && inToc) {
                            tocDepth--
                            if (tocDepth <= 0) inToc = false
                        }
                    }
                }
                event = parser.next()
            }
        }
        return out
    }

    private fun readEntry(zip: ZipFile, path: String): ByteArray? {
        val attempts = listOfNotNull(
            path,
            runCatching { URLDecoder.decode(path, "UTF-8") }.getOrNull()
        ).distinct()
        for (name in attempts) {
            val entry = zip.getEntry(name) ?: continue
            zip.getInputStream(entry).use { return it.readBytes() }
        }
        return null
    }

    private fun resolve(base: String, href: String): String {
        var path = href.substringBefore('#').substringBefore('?')
        path = runCatching { URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
        if (path.startsWith("/")) return path.removePrefix("/")
        val parts = if (base.isEmpty()) mutableListOf() else base.split('/').toMutableList()
        for (seg in path.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun newPullParser(): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()

    private fun parseContainer(xml: ByteArray): String? = runCatching {
        val parser = newPullParser()
        parser.setInput(xml.inputStream(), null)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "rootfile") {
                val path = parser.getAttributeValue(null, "full-path")
                    ?: parser.getAttributeValue("urn:oasis:names:tc:opendocument:xmlns:container", "full-path")
                if (!path.isNullOrBlank()) return path
            }
            event = parser.next()
        }
        null
    }.getOrNull()

    private fun parseOpf(xml: ByteArray): Opf {
        val parser = newPullParser()
        parser.setInput(xml.inputStream(), null)

        var title: String? = null
        var author: String? = null
        var coverId: String? = null
        val manifest = LinkedHashMap<String, OpfItem>()
        val spine = mutableListOf<String>()
        var spineTocId: String? = null

        var capture: String? = null
        val textBuf = StringBuilder()
        var inMetadata = false
        var currentMetaName: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name
                    when (name) {
                        "metadata" -> inMetadata = true
                        "manifest" -> inMetadata = false
                        "spine" -> {
                            inMetadata = false
                            // EPUB2 points at its NCX from here
                            val toc = parser.getAttributeValue(null, "toc")
                            if (!toc.isNullOrBlank()) spineTocId = toc
                        }
                        "item" -> {
                            val id = parser.getAttributeValue(null, "id")
                            val href = parser.getAttributeValue(null, "href")
                            val media = parser.getAttributeValue(null, "media-type") ?: ""
                            val props = parser.getAttributeValue(null, "properties") ?: ""
                            if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                                manifest[id] = OpfItem(id, href, media, props.split(Regex("\\s+")).toSet())
                            }
                        }
                        "itemref" -> {
                            val idref = parser.getAttributeValue(null, "idref")
                            if (!idref.isNullOrBlank()) spine.add(idref)
                        }
                        "meta" -> {
                            if (inMetadata) {
                                currentMetaName = parser.getAttributeValue(null, "name")
                                val content = parser.getAttributeValue(null, "content")
                                if (currentMetaName == "cover" && !content.isNullOrBlank()) {
                                    coverId = content
                                }
                            }
                        }
                        else -> {
                            if (inMetadata) {
                                capture = when (name) {
                                    "title" -> "title"
                                    "creator" -> if (author == null) "author" else null
                                    else -> null
                                }
                                textBuf.clear()
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (capture != null) textBuf.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    if (capture != null && parser.name == capture) {
                        val value = textBuf.toString().trim()
                        when (capture) {
                            "title" -> if (title == null && value.isNotEmpty()) title = value
                            "author" -> if (value.isNotEmpty()) author = value
                        }
                        capture = null
                        textBuf.clear()
                    }
                    if (parser.name == "metadata") inMetadata = false
                }
            }
            event = parser.next()
        }
        return Opf(title, author, coverId, manifest, spine, spineTocId)
    }

    /** Parses one XHTML file into its paragraphs, title and anchor table. */
    internal fun parseXhtml(input: InputStream): XhtmlContent {
        val html = sanitizeEntities(String(readAll(input), Charsets.UTF_8))
        val parser = newPullParser()
        parser.setInput(StringReader(html))

        val paragraphs = mutableListOf<String>()
        val anchors = LinkedHashMap<String, Int>()
        val sb = StringBuilder()
        var inBlock = false
        var inSkip = 0
        var inTitleTag = false
        var title: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.lowercase()
                    // record where every id sits, so a table of contents can
                    // cut this file at its anchors later. A block that is
                    // being built right now lands at `paragraphs.size` once it
                    // closes, and so does the next block when none is open —
                    // both give the paragraph the anchor points at.
                    if (inSkip == 0 && !inTitleTag && anchors.size < 4096) {
                        val anchorId = parser.getAttributeValue(null, "id")
                            ?: parser.getAttributeValue(XML_ID_NS, "id")
                            ?: parser.getAttributeValue(null, "name")
                        if (!anchorId.isNullOrBlank() && !anchors.containsKey(anchorId)) {
                            anchors[anchorId] = paragraphs.size
                        }
                    }
                    when {
                        name == "script" || name == "style" -> inSkip++
                        name == "title" -> inTitleTag = true
                        inSkip == 0 && name in blockTags -> {
                            if (!inBlock) sb.clear()
                            inBlock = true
                        }
                        name == "br" && inBlock -> sb.append(' ')
                        name == "hr" && inBlock -> {
                            val t = sb.toString().trim()
                            if (t.isNotEmpty()) paragraphs.add(t)
                            sb.clear()
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inSkip == 0 && !inTitleTag && inBlock) sb.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name.lowercase()
                    if (name in blockTags && inBlock) {
                        val text = sb.toString().replace(Regex("[ \\t\\x0B\\f]+"), " ").trim()
                        if (text.isNotEmpty()) {
                            paragraphs.add(text)
                            if (title == null && name in headingTags && text.length <= 200) {
                                title = text
                            }
                        }
                        sb.clear()
                        inBlock = false
                    }
                    if (name == "script" || name == "style") inSkip--
                    if (name == "title") inTitleTag = false
                }
            }
            event = parser.next()
        }
        return XhtmlContent(title, paragraphs, anchors)
    }

    private fun readAll(input: InputStream): ByteArray {
        input.use { return it.readBytes() }
    }

    private val entityMap = mapOf(
        "nbsp" to " ", "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "mdash" to "\u2014", "ndash" to "\u2013", "hellip" to "\u2026",
        "lsquo" to "\u2018", "rsquo" to "\u2019", "ldquo" to "\u201C", "rdquo" to "\u201D",
        "bull" to "\u2022", "middot" to "\u00B7", "copy" to "\u00A9", "reg" to "\u00AE",
        "trade" to "\u2122", "deg" to "\u00B0", "plusmn" to "\u00B1", "sect" to "\u00A7",
        "para" to "\u00B6", "euro" to "\u20AC", "pound" to "\u00A3", "yen" to "\u00A5",
        "cent" to "\u00A2", "times" to "\u00D7", "divide" to "\u00F7", "minus" to "\u2212",
        "frac12" to "\u00BD", "frac14" to "\u00BC", "frac34" to "\u00BE",
        "larr" to "\u2190", "rarr" to "\u2192", "uarr" to "\u2191", "darr" to "\u2193",
        "harr" to "\u2194", "ne" to "\u2260", "le" to "\u2264", "ge" to "\u2265",
        "alpha" to "\u03B1", "beta" to "\u03B2", "gamma" to "\u03B3", "delta" to "\u03B4",
        "pi" to "\u03C0", "sigma" to "\u03C3", "omega" to "\u03C9", "mu" to "\u03BC",
        "shy" to "", "zwj" to "", "zwnj" to "", "thinsp" to " ", "ensp" to " ", "emsp" to " "
    )

    private val namedEntityRegex = Regex("&([a-zA-Z][a-zA-Z0-9]{1,31});")

    internal fun sanitizeEntities(html: String): String {
        if ('&' !in html) return html
        return namedEntityRegex.replace(html) { m ->
            entityMap[m.groupValues[1]] ?: " "
        }
    }
}
