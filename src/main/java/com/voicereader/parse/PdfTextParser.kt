package com.voicereader.parse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.voicereader.data.BookFormat
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File

object PdfTextParser {

    fun parse(file: File): ParsedBook {
        var docTitle: String? = null
        var docAuthor: String? = null
        val chapters = mutableListOf<Chapter>()

        PDDocument.load(file).use { doc ->
            docTitle = doc.documentInformation?.title?.takeIf { it.isNotBlank() }
            docAuthor = doc.documentInformation?.author?.takeIf { it.isNotBlank() }
            val stripper = PDFTextStripper()
            val pageCount = doc.numberOfPages
            for (page in 1..pageCount) {
                stripper.startPage = page
                stripper.endPage = page
                val text = stripper.getText(doc)
                val paragraphs = textToParagraphs(text)
                chapters.add(Chapter("Page $page", paragraphs))
            }
        }

        val finalChapters = chapters.ifEmpty {
            listOf(Chapter("Page 1", listOf("")))
        }

        return ParsedBook(
            title = docTitle ?: file.nameWithoutExtension,
            author = docAuthor,
            format = BookFormat.PDF,
            chapters = finalChapters,
            cover = renderPageOne(file)
        )
    }

    internal fun textToParagraphs(text: String): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()

        fun flush() {
            val t = sb.toString().trim()
            if (t.isNotEmpty()) result.add(t)
            sb.clear()
        }

        for (raw in text.split(Regex("\r?\n"))) {
            val line = raw.trim()
            if (line.isEmpty()) {
                flush()
                continue
            }
            if (sb.isEmpty()) {
                sb.append(line)
            } else {
                val hyphenated = sb.last() == '-' &&
                    line.first().let { it.isLowerCase() || it in '\u0430'..'\u044F' }
                if (hyphenated) {
                    sb.deleteCharAt(sb.length - 1)
                    sb.append(line)
                } else {
                    sb.append(' ').append(line)
                }
            }
            // Safety valve for pages without blank lines
            if (sb.length > 900) {
                val cut = sb.lastIndexOf(' ')
                if (cut > 700) {
                    result.add(sb.substring(0, cut).trim())
                    sb.delete(0, cut + 1)
                }
            }
        }
        flush()
        return result
    }

    private fun renderPageOne(file: File): ByteArray? {
        return try {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        var bmp: Bitmap? = null
        try {
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount == 0) return null
            page = renderer.openPage(0)
            val width = 480
            val height = (width * page.height.toFloat() / page.width.toFloat())
                .toInt()
                .coerceAtLeast(1)
            bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
            out.toByteArray()
        } finally {
            bmp?.recycle()
            try { page?.close() } catch (_: Exception) {}
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd.close() } catch (_: Exception) {}
        }
    } catch (_: Exception) {
        null
        }
    }
}
