package com.voicereader.parse

import android.util.Base64
import com.voicereader.data.BookFormat
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

object Fb2Parser {

    fun parse(file: File): ParsedBook {
        val xmlBytes = openFb2Content(file)
        val xml = decodeXml(xmlBytes)
        return parseXml(xml, file.nameWithoutExtension)
    }

    /** Handles plain .fb2, .fb2.zip and PK-wrapped archives. */
    private fun openFb2Content(file: File): ByteArray {
        val head = ByteArray(4)
        val read = file.inputStream().use { s ->
            var off = 0
            while (off < 4) {
                val r = s.read(head, off, 4 - off)
                if (r < 0) break
                off += r
            }
            off
        }
        val isZip = read >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        if (!isZip) return file.readBytes()

        ZipInputStream(file.inputStream()).use { zin ->
            var entry = zin.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.lowercase().endsWith(".fb2")) {
                    return zin.readBytes()
                }
                entry = zin.nextEntry
            }
        }
        ZipInputStream(file.inputStream()).use { zin ->
            var entry = zin.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) return zin.readBytes()
                entry = zin.nextEntry
            }
        }
        throw IllegalStateException("No FB2 content found in archive")
    }

    private fun decodeXml(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        }
        val head = String(bytes, 0, minOf(400, bytes.size), StandardCharsets.ISO_8859_1)
        val enc = Regex("encoding\\s*=\\s*[\"']([\\w-]+)[\"']", RegexOption.IGNORE_CASE)
            .find(head)?.groupValues?.get(1)
        val charset = try {
            if (enc != null) Charset.forName(enc) else null
        } catch (_: Exception) {
            null
        }
        return String(bytes, charset ?: StandardCharsets.UTF_8)
    }

    private fun newParser(): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()

    private class ChapterBuilder {
        var title: String = ""
        val paragraphs: MutableList<String> = mutableListOf()
    }

    private fun parseXml(xml: String, fallbackTitle: String): ParsedBook {
        val parser = newParser()
        parser.setInput(StringReader(xml))

        var title: String? = null
        var author: String? = null
        var coverpageHref: String? = null
        var coverBytes: ByteArray? = null

        val builders = mutableListOf<ChapterBuilder>()
        val sectionStack = ArrayDeque<ChapterBuilder>()

        var inTitleInfo = false
        var inDescription = false
        var inBody = false
        var depth = 0

        var capture: String? = null
        val buf = StringBuilder()
        var authorParts = mutableListOf<String>()

        var binaryBuf: StringBuilder? = null
        var binaryId: String? = null
        var skipDepth = 0

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name
                    depth++
                    if (skipDepth > 0) {
                        skipDepth++
                    } else when {
                        name == "description" -> {
                            inDescription = true
                            inTitleInfo = true
                        }
                        name == "book-title" && inTitleInfo -> {
                            capture = "book-title"; buf.clear()
                        }
                        name == "author" && inTitleInfo -> {
                            authorParts = mutableListOf()
                            capture = "author"
                        }
                        name == "first-name" && capture == "author" -> {
                            capture = "first-name"; buf.clear()
                        }
                        name == "middle-name" && capture == "author" -> {
                            capture = "middle-name"; buf.clear()
                        }
                        name == "last-name" && capture == "author" -> {
                            capture = "last-name"; buf.clear()
                        }
                        name == "coverpage" && inDescription -> {
                            val href = parser.getAttributeValue(null, "href")
                            if (!href.isNullOrBlank()) coverpageHref = href
                        }
                        name == "body" -> {
                            inBody = true
                            capture = null
                        }
                        name == "section" && inBody -> {
                            val builder = ChapterBuilder()
                            sectionStack.addLast(builder)
                            builders.add(builder)
                        }
                        name == "title" && sectionStack.isNotEmpty() -> {
                            capture = "section-title"; buf.clear()
                        }
                        name == "p" && sectionStack.isNotEmpty() && capture == null -> {
                            capture = "p"; buf.clear()
                        }
                        name == "line" && sectionStack.isNotEmpty() && capture == null -> {
                            capture = "p"; buf.clear()
                        }
                        name == "binary" -> {
                            val id = parser.getAttributeValue(null, "id")
                            val target = coverpageHref?.removePrefix("#")
                            val isTarget = (target != null && id == target) ||
                                (target == null && binaryBuf == null)
                            if (isTarget) {
                                binaryBuf = StringBuilder()
                                binaryId = id
                            } else {
                                skipDepth = depth
                            }
                        }
                        name == "image" || name == "empty-line" || name == "epigraph" ||
                            name == "cite" || name == "subtitle" -> skipDepth = depth
                    }
                }
                XmlPullParser.TEXT -> {
                    if (binaryBuf != null && skipDepth == 0) {
                        binaryBuf?.append(parser.text)
                    } else if (capture != null && skipDepth == 0) {
                        buf.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name
                    if (skipDepth > 0) {
                        if (depth == skipDepth) skipDepth = 0
                    } else when (name) {
                        "book-title" -> {
                            if (capture == "book-title") {
                                val v = buf.toString().trim()
                                if (v.isNotEmpty()) title = v
                                capture = null; buf.clear()
                            }
                        }
                        "first-name", "middle-name", "last-name" -> {
                            if (capture == name) {
                                val v = buf.toString().trim()
                                if (v.isNotEmpty()) authorParts.add(v)
                                capture = "author"; buf.clear()
                            }
                        }
                        "author" -> {
                            if (author == null && authorParts.isNotEmpty()) {
                                author = authorParts.joinToString(" ")
                            }
                            if (capture == "author") capture = null
                            buf.clear()
                        }
                        "description" -> {
                            inDescription = false
                            inTitleInfo = false
                        }
                        "title" -> {
                            if (capture == "section-title") {
                                val v = buf.toString().replace('\n', ' ').trim()
                                val builder = sectionStack.lastOrNull()
                                if (builder != null && builder.title.isEmpty() && v.isNotEmpty()) {
                                    builder.title = v
                                }
                                capture = null; buf.clear()
                            }
                        }
                        "p", "line" -> {
                            if (capture == "p") {
                                val v = buf.toString().trim()
                                if (v.isNotEmpty()) sectionStack.lastOrNull()?.paragraphs?.add(v)
                                capture = null; buf.clear()
                            }
                        }
                        "section" -> {
                            if (sectionStack.isNotEmpty()) sectionStack.removeLast()
                        }
                        "body" -> {
                            inBody = false
                            sectionStack.clear()
                        }
                        "binary" -> {
                            binaryBuf?.let { raw ->
                                val data = raw.filterNot { it.isWhitespace() }.toString()
                                if (data.isNotEmpty()) {
                                    val decoded = runCatching {
                                        Base64.decode(data, Base64.DEFAULT)
                                    }.getOrNull()
                                    if (decoded != null) {
                                        val target = coverpageHref?.removePrefix("#")
                                        if (coverBytes == null || (target != null && binaryId == target)) {
                                            coverBytes = decoded
                                        }
                                    }
                                }
                            }
                            binaryBuf = null
                            binaryId = null
                        }
                    }
                    depth--
                }
            }
            event = parser.next()
        }

        val finalTitle = title ?: fallbackTitle
        val chapters = builders.filter { it.paragraphs.isNotEmpty() }
            .mapIndexed { i, b ->
                Chapter(b.title.ifBlank { "Chapter ${i + 1}" }, b.paragraphs.toList())
            }
            .ifEmpty { listOf(Chapter(finalTitle, listOf(""))) }

        return ParsedBook(
            title = finalTitle,
            author = author,
            format = BookFormat.FB2,
            chapters = chapters,
            cover = coverBytes
        )
    }
}
