package com.voicereader.data

enum class BookFormat(val label: String, val extension: String) {
    TXT("TXT", "txt"),
    EPUB("EPUB", "epub"),
    FB2("FB2", "fb2"),
    PDF("PDF", "pdf");

    companion object {
        fun fromName(name: String): BookFormat? {
            val lower = name.lowercase()
            return when {
                lower.endsWith(".txt") -> TXT
                lower.endsWith(".epub") -> EPUB
                lower.endsWith(".fb2") || lower.endsWith(".fb2.zip") || lower.endsWith(".fb2z") -> FB2
                lower.endsWith(".pdf") -> PDF
                else -> null
            }
        }
    }
}

data class ReadingPosition(
    val chapterIndex: Int = 0,
    val paragraphIndex: Int = 0,
    val percent: Int = 0,
    // Exact character offset into the unified book text. Page numbers and
    // paragraph indices shift whenever the TextMeasurer re-measures the
    // viewport (rotation, font change), but a char offset always names the
    // same spot in the text — restoring from it can never drift.
    // -1 = legacy save that predates char offsets.
    val charOffset: Int = -1
)

data class Bookmark(
    val chapterIndex: Int,
    val paragraphIndex: Int,
    val addedAt: Long = 0L,
    // Char offset of the page the bookmark was taken on, so the jump
    // resolves to that exact page after any re-measure (-1 = legacy).
    val charOffset: Int = -1
)

data class BookMeta(
    val id: String,
    val format: BookFormat,
    val title: String,
    val author: String?,
    val addedAt: Long,
    val position: ReadingPosition = ReadingPosition(),
    val coverFileName: String? = null,
    val bookmarks: List<Bookmark> = emptyList(),
    val favorite: Boolean = false,
    val folder: String? = null,
    // Where this copy was imported from: original file name, byte size and
    // document URI. Folder re-scans match on these so an entry that already
    // has reading progress and bookmarks is never replaced by a duplicate.
    // null / -1 = imported before source tracking existed.
    val sourceName: String? = null,
    val sourceSize: Long = -1L,
    val sourceUri: String? = null
) {
    val fileName: String get() = "$id.${format.extension}"
}
