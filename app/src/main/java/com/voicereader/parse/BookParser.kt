package com.voicereader.parse

import com.voicereader.data.BookFormat
import java.io.File

object BookParser {

    fun parse(file: File, format: BookFormat): ParsedBook = when (format) {
        BookFormat.TXT -> TxtParser.parse(file)
        BookFormat.EPUB -> EpubParser.parse(file)
        BookFormat.FB2 -> Fb2Parser.parse(file)
        BookFormat.PDF -> PdfTextParser.parse(file)
    }
}
