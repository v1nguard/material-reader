package com.voicereader.parse

import com.voicereader.data.BookFormat

data class Chapter(
    val title: String,
    val paragraphs: List<String>
)

data class ParsedBook(
    val title: String,
    val author: String?,
    val format: BookFormat,
    val chapters: List<Chapter>,
    val cover: ByteArray? = null
) {
    /** Global paragraph index at which each chapter starts (non-overlapping). */
    val chapterOffsets: IntArray by lazy {
        val arr = IntArray(chapters.size)
        var acc = 0
        for (i in chapters.indices) {
            arr[i] = acc
            acc += chapters[i].paragraphs.size
        }
        arr
    }

    val totalParagraphs: Int by lazy {
        if (chapters.isEmpty()) 0 else chapterOffsets.last() + chapters.last().paragraphs.size
    }

    /**
     * Character offset of every paragraph inside the single unified book
     * text (paragraphs joined by one newline). Chapter boundaries always
     * fall on paragraph boundaries, so these offsets are exact and never
     * overlap.
     */
    val paragraphCharOffsets: IntArray by lazy {
        val arr = IntArray(totalParagraphs)
        var acc = 0
        var idx = 0
        for (ch in chapters) {
            for (p in ch.paragraphs) {
                if (idx < arr.size) arr[idx] = acc
                idx++
                acc += p.length + 1 // +1 = the newline that joins paragraphs
            }
        }
        arr
    }

    /**
     * Exact, non-overlapping `startCharOffset` of every chapter in the
     * unified text: chapter k owns [chapterCharOffsets[k], chapterCharOffsets[k + 1]).
     */
    val chapterCharOffsets: IntArray by lazy {
        val arr = IntArray(chapters.size)
        for (i in chapters.indices) {
            arr[i] = paragraphCharOffsets.getOrElse(chapterOffsets[i]) { 0 }
        }
        arr
    }

    /** Read-only chapter lookup for a global paragraph index. */
    fun chapterForParagraph(globalParagraph: Int): Int {
        if (chapters.isEmpty()) return 0
        val p = globalParagraph.coerceIn(0, (totalParagraphs - 1).coerceAtLeast(0))
        var lo = 0
        var hi = chapterOffsets.size - 1
        var ans = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (chapterOffsets[mid] <= p) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    /** Read-only chapter lookup for a character offset in the unified text. */
    fun chapterForCharOffset(offset: Int): Int {
        if (chapters.isEmpty()) return 0
        val off = offset.coerceAtLeast(0)
        var lo = 0
        var hi = chapterCharOffsets.size - 1
        var ans = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (chapterCharOffsets[mid] <= off) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}
