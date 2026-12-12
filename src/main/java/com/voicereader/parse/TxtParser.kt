package com.voicereader.parse

import com.voicereader.data.BookFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

object TxtParser {

    fun parse(file: File): ParsedBook {
        val bytes = file.readBytes()
        val text = decode(bytes)
        val blocks = splitParagraphs(text)
        val chapters = splitChapters(blocks, file.nameWithoutExtension)
        return ParsedBook(
            title = file.nameWithoutExtension,
            author = null,
            format = BookFormat.TXT,
            chapters = chapters
        )
    }

    internal fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        }
        return try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            val as1251 = String(bytes, Charset.forName("windows-1251"))
            val as1252 = String(bytes, Charset.forName("windows-1252"))
            if (cyrillicCount(as1251) >= cyrillicCount(as1252)) as1251 else as1252
        }
    }

    private fun cyrillicCount(s: String): Int {
        var n = 0
        for (ch in s) if (ch in '\u0400'..'\u04FF') n++
        return n
    }

    internal fun splitParagraphs(text: String): List<String> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val byBlank = normalized.split(Regex("\n[ \t]*\n+"))
            .map { block ->
                block.replace(Regex("[ \t]*\n[ \t]*"), " ").trim()
            }
            .filter { it.isNotEmpty() }
        if (byBlank.size > 1) return byBlank

        // No blank lines: either one line per paragraph, or hard-wrapped prose.
        val lines = normalized.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return listOf("")
        val avgLen = lines.sumOf { it.length }.toDouble() / lines.size
        if (lines.size < 3 || avgLen > 120) return lines

        // Hard-wrapped: join lines until a sentence ends and the next starts a new one.
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        for (line in lines) {
            if (sb.isEmpty()) {
                sb.append(line)
                continue
            }
            val prev = sb.last()
            val endsSentence = prev == '.' || prev == '!' || prev == '?' || prev == '\u2026' ||
                prev == '\u00bb' || prev == '"' || prev == '\u201d'
            val startsNew = line.first().isUpperCase() || line.first() == '\u00ab' ||
                line.first() == '"' || line.first() == '\u201c'
            if (endsSentence && startsNew) {
                result.add(sb.toString())
                sb.clear()
                sb.append(line)
            } else {
                sb.append(' ').append(line)
            }
        }
        if (sb.isNotEmpty()) result.add(sb.toString())
        return result
    }

    private val headingRegex = Regex(
        """^\s*(?:chapter|part|book|section|appendix|glava|gl|глава|гл|часть|раздел|приложение)\.?\s+(?:\d+|[ivxlc]+|[a-zа-яё]{1,20})\s*$""",
        RegexOption.IGNORE_CASE
    )

    internal fun splitChapters(blocks: List<String>, fallbackTitle: String): List<Chapter> {
        if (blocks.isEmpty()) return listOf(Chapter(fallbackTitle, listOf("")))

        val titles = mutableListOf<String>()
        val chapters = mutableListOf<MutableList<String>>()
        var current = mutableListOf<String>()
        var currentTitle = fallbackTitle
        var splits = 0

        for (b in blocks) {
            val isHeading = b.length <= 120 && headingRegex.matches(b)
            if (isHeading && current.isNotEmpty()) {
                chapters.add(current)
                titles.add(currentTitle)
                current = mutableListOf()
                currentTitle = b
                splits++
            } else if (isHeading && current.isEmpty()) {
                currentTitle = b
            } else {
                current.add(b)
            }
        }
        chapters.add(current)
        titles.add(currentTitle)

        if (splits < 2) return listOf(Chapter(fallbackTitle, blocks))
        return chapters.mapIndexedNotNull { i, ps ->
            if (ps.isEmpty()) null else Chapter(titles[i], ps)
        }.ifEmpty { listOf(Chapter(fallbackTitle, blocks)) }
    }
}
