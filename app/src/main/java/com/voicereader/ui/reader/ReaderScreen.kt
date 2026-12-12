package com.voicereader.ui.reader

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.voicereader.VoiceReaderApp
import com.voicereader.data.AppSettings
import com.voicereader.data.Bookmark
import com.voicereader.data.ChromeMode
import com.voicereader.data.ParagraphAlign
import com.voicereader.data.ReadingLayout
import com.voicereader.data.ReadingPosition
import com.voicereader.data.TextColor
import com.voicereader.parse.ParsedBook
import com.voicereader.tts.TtsController
import com.voicereader.tts.TtsMediaBridge
import com.voicereader.tts.TtsMediaService
import com.voicereader.ui.PageColors
import com.voicereader.ui.SettingsSheet
import com.voicereader.ui.fontFamilyFor
import com.voicereader.ui.pageColorsFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Index of the entry whose range [starts[i], starts[i + 1]) contains
 * [offset] — the largest i with starts[i] <= offset. This is how a saved
 * char offset becomes the page (or paragraph) that holds it once the
 * TextMeasurer pagination exists; `starts` must be non-decreasing.
 */
private fun indexForOffset(starts: IntArray, offset: Int): Int {
    if (starts.isEmpty()) return 0
    val off = offset.coerceAtLeast(0)
    var lo = 0
    var hi = starts.size - 1
    var ans = 0
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (starts[mid] <= off) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

/**
 * Page whose character range [startCharOffset, endCharOffset) holds
 * [offset]: page i starts at `starts[i]` and ends where the next page
 * begins — the last page ends at [bookLength]. This is the restore lookup
 * for a saved char offset; because saves store the page's MIDPOINT, such a
 * value can never sit on a boundary index, so it can never resolve to the
 * neighbouring page — no off-by-one on reopen. This is exactly
 * `pages.indexOfFirst { offset in it.startCharOffset until it.endCharOffset }`
 * with `indexOfLast { it.startCharOffset <= offset }` as the end-of-book
 * fallback (`ans` starts at the last page), in binary-search form. Empty
 * pages (duplicate starts) are skipped automatically: their end is not
 * past the offset.
 */
private fun pageForOffset(starts: IntArray, offset: Int, bookLength: Int): Int {
    if (starts.isEmpty()) return 0
    val off = offset.coerceAtLeast(0)
    // binary search for the FIRST page whose end is past the offset
    var lo = 0
    var hi = starts.size - 1
    var ans = starts.size - 1 // at/after the book's end → last page
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        val end = starts.getOrNull(mid + 1)
            ?: bookLength.coerceAtLeast(starts[mid])
        if (off < end) {
            ans = mid
            hi = mid - 1
        } else {
            lo = mid + 1
        }
    }
    return if (off < starts[0]) 0 else ans
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReaderScreen(
    app: VoiceReaderApp,
    bookId: String,
    onBack: () -> Unit
) {
    val settings = app.settings
    val context = LocalContext.current
    // tick played when the reading page's long-press toggles a bookmark
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val books by app.repository.books.collectAsState()
    val meta = books.find { it.id == bookId }

    var parsed by remember { mutableStateOf<ParsedBook?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reloadTick by remember { mutableStateOf(0) }

    // paragraphIndex is a GLOBAL index into the unified book text (all
    // chapters flattened). The active chapter is deliberately NOT state —
    // it is derived from the visible page further down, so a chapter
    // change can never feed back into pagination or move the page.
    var paragraphIndex by remember { mutableStateOf(0) }
    // a scroll request is an EXACT character offset in the unified book
    // text — it is resolved into a page/paragraph only once the pager has
    // been measured (see the scroll-apply effect below)
    var pendingCharScroll by remember { mutableStateOf<Int?>(null) }
    var scrollEpoch by remember { mutableStateOf(0) }

    val tts = remember { TtsController(context) }
    var playbackRequested by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    // the bookmark list has its own sheet (tap the bookmark icon)
    var showBookmarks by remember { mutableStateOf(false) }
    var showPlayer by remember { mutableStateOf(false) }
    // page/paragraph the user is dragging to with the bottom scrub bar
    var scrubTarget by remember { mutableStateOf<Int?>(null) }
    // reading mode: tapping the page hides/shows the top bar and the page bar
    var chromeVisible by remember { mutableStateOf(true) }
    // bumped whenever the USER changes the visible page (swipe, bar, scrub,
    // chapter jump) — the voice re-anchors on the opened page after this
    var userPageSeq by remember { mutableStateOf(0) }
    // true only after the saved position has actually been applied — until
    // then the page-tracking effects and the position saver stay hands-off.
    // Without this gate a tracker emission (page 0 of the fresh pager) could
    // overwrite the restored position and get persisted, so every open
    // landed somewhere else ("random page on open").
    var positionRestored by remember { mutableStateOf(false) }
    // Exact char offset where the visible position starts (top of the
    // visible page in horizontal, first visible paragraph in vertical).
    // Page INDICES only mean something for one measured pagination, so
    // re-anchoring and progress saving both go through this char offset
    // instead — it survives every re-measure and can never drift.
    var exactChar by remember { mutableStateOf(-1) }
    // Bumped ONLY by user-driven position changes (page turn, swipe, scrub,
    // chapter/bookmark jump). The progress saver fires on this and never on
    // composition, measuring or TTS follow-scrolls — a half-measured page
    // can therefore never overwrite a good save.
    var persistSeq by remember { mutableStateOf(0) }

    // Android 13+: the TTS control notification needs POST_NOTIFICATIONS —
    // asked the first time the user starts playback. Denied playback still
    // works; the shade/lock-screen controls just stay hidden.
    val notifyPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* result ignored — playback never blocks on it */ }
    fun ensureNotifyPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
        ) {
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Cover art for the media notification (falls back to the app icon
    // inside the service when null).
    var coverBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(meta?.coverFileName) {
        val file = meta?.let { app.repository.coverFor(it) }
        coverBitmap = if (file != null && file.exists()) {
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.absolutePath) }
        } else {
            null
        }
    }


    val listState = rememberLazyListState()

    val totalChapters = parsed?.chapters?.size ?: 0

    // The whole book is one flat paragraph list: pages run straight through
    // chapter boundaries, so turning a page can never skip or repeat text.
    // The dominant script is sampled from the BOOK, never from the visible
    // chapter — a chapter-dependent style would re-paginate the moment the
    // derived chapter index changed, which is the very jump we removed.
    val bookText = remember(parsed) {
        val flat = parsed?.chapters?.flatMap { it.paragraphs } ?: emptyList()
        val sample = StringBuilder(2000)
        for (p in flat) {
            sample.append(p)
            if (sample.length >= 2000) break
        }
        flat to TtsController.detectLanguage(sample.toString())
    }
    val allParagraphs: List<String> = bookText.first
    val hyphenLang: String = bookText.second
    // length of the unified book text (paragraphs joined by one newline) —
    // the denominator for char-offset based progress
    val bookCharLength = remember(allParagraphs) {
        if (allParagraphs.isEmpty()) 0
        else allParagraphs.sumOf { it.length + 1 } - 1
    }

    // --- reading style ---
    val page = pageColorsFor(settings.pagePreset, MaterialTheme.colorScheme)
        .let { p ->
            val forced = when (settings.textColor) {
                TextColor.AUTO -> null
                TextColor.BLACK -> Color.Black
                TextColor.DARK_GRAY -> Color(0xFF424242)
                TextColor.GRAY -> Color(0xFF9E9E9E)
                TextColor.WHITE -> Color.White
                TextColor.BROWN -> Color(0xFF5B4636)
            }
            if (forced != null) p.copy(text = forced) else p
        }
    val bodyFont = fontFamilyFor(settings.fontPreset)
    val paragraphStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = settings.textSize.sp,
        lineHeight = (settings.textSize * settings.lineSpacing).sp,
        fontFamily = bodyFont,
        textAlign = when (settings.paragraphAlign) {
            ParagraphAlign.LEFT -> TextAlign.Start
            ParagraphAlign.CENTER -> TextAlign.Center
            ParagraphAlign.RIGHT -> TextAlign.End
            ParagraphAlign.JUSTIFY -> TextAlign.Justify
        },
        // native platform hyphenation, driven by the reader's Hyphenation
        // toggle: Auto breaks long words at line ends (a narrow justified
        // line stops stretching), None never breaks words
        hyphens = if (settings.hyphenationEnabled) Hyphens.Auto else Hyphens.None,
        // Paragraph = high-quality breaking that pairs with native
        // hyphenation; Simple = plain greedy breaking without it
        lineBreak = if (settings.hyphenationEnabled) LineBreak.Paragraph else LineBreak.Simple,
        // localeList selects the Minikin hyphenation dictionary — without
        // it the device locale decides and a ru book on an en device gets
        // no (or wrong) hyphenation
        localeList = LocaleList(Locale(hyphenLang))
    )

    // The style feeds both the rendered text and the paginator. Re-measuring
    // the WHOLE book on every slider tick makes a large book stutter, so both
    // see the style only once it has settled: text and page breaks always
    // agree, they just follow the slider ~200 ms after the last move.
    var paginatedStyle by remember { mutableStateOf(paragraphStyle) }
    LaunchedEffect(paragraphStyle) {
        if (paginatedStyle != paragraphStyle) {
            delay(200)
            paginatedStyle = paragraphStyle
        }
    }

    // --- horizontal pagination (measured pages) ---
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    // The reading area is first measured with the PRE-INSET viewport (system
    // bars / insets not applied yet) and re-measured once they settle —
    // paginating on that first value made the initial open differ from later
    // ones by a line, which shifted restores by one page (185 → 184). Only a
    // size that stays unchanged across the settle delay becomes real input,
    // so every open paginates on the SAME final dimensions.
    var settledBoxSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(boxSize) {
        if (boxSize.width <= 0 || boxSize.height <= 0) {
            settledBoxSize = IntSize.Zero
            return@LaunchedEffect
        }
        delay(150) // let insets / system-bar animations land
        // if the size changed meanwhile, the key change cancelled this wait
        // and restarted it — only a size stable for the whole delay commits
        settledBoxSize = boxSize
    }
    // The page count MUST live in snapshot state: Pager caches its item
    // provider content in a derivedStateOf that only rebuilds when it
    // observes a state read. A plain array is invisible to Compose, so the
    // cached item count could fall behind the live count and PagerMeasure
    // would crash with IndexOutOfBoundsException (getKey on a shrunken
    // list) during a drag or chapter switch. Reading an int state here
    // invalidates that cache on every count change.
    val pageCountState = remember { mutableIntStateOf(0) }
    // NOTE: bookmarks are deliberately NOT an input to pagination — the
    // bookmark mark sits in the left margin and adds no height, so adding
    // or removing a bookmark never re-measures the book and the page
    // under the reader never jumps.
    // NOTE: the chapter index is deliberately NOT an input either. Pages are
    // measured once for the whole book, so the chapter can be looked up from
    // the visible page instead of driving it.

    // The full-book measurement is one TextMeasurer.measure per paragraph —
    // for a large book that is far too much work for a composition pass, and
    // doing it there froze the first frames of every book open. It now runs
    // on a background dispatcher inside this effect and swaps in atomically
    // when finished; until then `pages` stays empty, which is exactly the
    // "measuring" state the reading area renders as a centered spinner.
    var pagination by remember { mutableStateOf(Pagination.EMPTY) }
    // NOTE: alignment / hyphenation are deliberately NOT keys — they only
    // change `paragraphStyle`, which reaches this effect through
    // `paginatedStyle` after the 200 ms settle guard. Keying them directly
    // would re-measure once with the OLD style and once more after the
    // guard — i.e. with mismatched line breaking.
    // The viewport key is the SETTLED size: pagination must wait for the
    // final post-inset dimensions so the first open measures exactly what
    // every later open measures.
    LaunchedEffect(
        allParagraphs, paginatedStyle, settledBoxSize,
        settings.readingLayout, density
    ) {
        if (settings.readingLayout == ReadingLayout.VERTICAL ||
            settledBoxSize.width <= 0 || settledBoxSize.height <= 0 ||
            allParagraphs.isEmpty()
        ) {
            pagination = Pagination.EMPTY
            return@LaunchedEffect
        }
        // limitedParallelism(1): only ONE whole-book measurement at a time —
        // a superseded run (font/viewport change) must not race the new one
        // inside the shared TextMeasurer
        val computed = withContext(Dispatchers.Default.limitedParallelism(1)) {
            val vPad = with(density) { 14.dp.toPx() }
            val hPad = with(density) { 32.dp.toPx() }
            // the trailing end-of-page spacer lives INSIDE this budget, so
            // content + spacer can never exceed the viewport — pages never
            // need scrolling
            val bottomGap = with(density) { 24.dp.toPx() }
            val textWidth = (settledBoxSize.width - hPad).toInt().coerceAtLeast(1)
            val avail = (settledBoxSize.height - bottomGap).coerceAtLeast(1f)

            // LINE-BASED PAGINATION: each paragraph is measured once with the
            // active style (font, size, line spacing, alignment) at the exact
            // viewport width, then its RENDERED lines are walked against the
            // remaining viewport height. A page is cut strictly at
            // getLineEnd(lastFittingLine), so pages fill up to their last
            // fitting line — only a chapter's final page is short — and long
            // paragraphs split cleanly across page boundaries instead of
            // being pushed whole into a half-empty page.

            // absolute char offset of every paragraph in the ORIGINAL book
            // text (before any soft-hyphen injection) — segments map back
            // into this coordinate system, which is also the one saved
            // positions and bookmarks are stored in
            val paraStart = IntArray(allParagraphs.size + 1)
            run {
                var acc = 0
                for (i in allParagraphs.indices) {
                    paraStart[i] = acc
                    acc += allParagraphs[i].length + 1
                }
                paraStart[allParagraphs.size] = acc
            }
            val segStartChar = ArrayList<Int>(allParagraphs.size)

            val segTexts = ArrayList<String>(allParagraphs.size)
            val segPara = ArrayList<Int>(allParagraphs.size)
            val out = ArrayList<List<Int>>(8)
            var page = ArrayList<Int>()
            var used = 0f

            fun startPage() {
                if (page.isNotEmpty()) out.add(page)
                page = ArrayList()
                used = 0f
            }

            // closes the segment covering lines [from..to] (inclusive) of
            // paragraph `pi` and puts it on the current page. The cut text
            // re-lays out to exactly these lines (same width + style, line-
            // aligned start), so the budget below matches what renders.
            fun commit(r: TextLayoutResult, pi: Int, src: String, from: Int, to: Int) {
                // exact ORIGINAL-text char where this segment begins: line
                // starts index the measured string, which IS the original
                // paragraph now (no soft-hyphen injection), so the offset
                // needs no translation
                segStartChar.add(paraStart[pi] + r.getLineStart(from))
                val raw = src.substring(r.getLineStart(from), r.getLineEnd(to))
                // a hard line break at the cut would re-layout as one extra
                // empty line — drop it (soft-wrap spaces are already excluded
                // by the visible line end)
                val t = if (raw.endsWith("\n") || raw.endsWith("\r")) {
                    raw.trimEnd('\n', '\r')
                } else {
                    raw
                }
                segTexts.add(t)
                segPara.add(pi)
                page.add(segTexts.size - 1)
                used += vPad + (r.getLineBottom(to) - r.getLineTop(from))
            }

            for (pi in allParagraphs.indices) {
                // a keys-change (font, size, viewport) cancels this run —
                // stop measuring instead of burning CPU on stale work
                if (!isActive) return@withContext Pagination.EMPTY
                // the raw paragraph is measured here and rendered later via
                // segTexts — the SAME string, so page boundaries always
                // match the display exactly (native hyphenation from the
                // shared style breaks lines identically in both)
                val text = allParagraphs[pi]
                if (text.isEmpty()) {
                    // empty paragraph = padding-only segment, so every
                    // paragraph stays addressable for TTS/scroll/bookmarks
                    if (used + vPad > avail) startPage()
                    segStartChar.add(paraStart[pi])
                    segTexts.add("")
                    segPara.add(pi)
                    page.add(segTexts.size - 1)
                    used += vPad
                    continue
                }
                val r = runCatching {
                    textMeasurer.measure(
                        text = text,
                        style = paginatedStyle,
                        constraints = Constraints(maxWidth = textWidth)
                    )
                }.getOrNull()
                if (r == null || r.lineCount == 0) {
                    // unmeasurable — place whole on its own page and fill the
                    // budget so the next paragraph starts fresh (the page's
                    // scroll fallback catches the rare overflow)
                    startPage()
                    segStartChar.add(paraStart[pi])
                    segTexts.add(text)
                    segPara.add(pi)
                    page.add(segTexts.size - 1)
                    used = avail
                    continue
                }
                var sLine = 0
                var sTop = r.getLineTop(0)
                var line = 0
                while (line < r.lineCount) {
                    val total = vPad + (r.getLineBottom(line) - sTop)
                    if (used + total > avail) {
                        if (line > sLine) {
                            // everything up to the previous line fits — cut
                            // there, then re-check this line against the
                            // space left on the new remainder
                            commit(r, pi, text, sLine, line - 1)
                            sLine = line
                            sTop = r.getLineTop(line)
                            continue
                        }
                        if (used > 0f) {
                            // not even one line fits what's left — flush
                            startPage()
                            continue
                        }
                        // a single line taller than a whole page (huge font):
                        // take it anyway so the chapter always progresses
                        commit(r, pi, text, sLine, line)
                        line++
                        sLine = line
                        sTop = if (line < r.lineCount) r.getLineTop(line) else 0f
                        continue
                    }
                    line++
                }
                // paragraph finished — close its last segment
                if (sLine < r.lineCount) commit(r, pi, text, sLine, r.lineCount - 1)
            }
            if (page.isNotEmpty()) out.add(page)
            if (out.isEmpty()) out.add(emptyList())

            // original paragraph -> its first segment (voice/scroll lookups)
            val paraSegStart = IntArray(allParagraphs.size) { -1 }
            for (s in segPara.indices) {
                if (paraSegStart[segPara[s]] < 0) paraSegStart[segPara[s]] = s
            }
            // segment -> the page it sits on: O(1) page lookups instead of
            // scanning every page of the whole book on each re-anchor
            val segPage = IntArray(segTexts.size)
            for ((pageIdx, segs) in out.withIndex()) {
                for (seg in segs) segPage[seg] = pageIdx
            }
            // exact ORIGINAL-text char offset at the top of every page.
            // Pages partition the book text, so a saved char offset always
            // falls inside exactly one [pageStartChar[i], pageStartChar[i+1])
            // range — that range lookup IS the restore path.
            val pageStartChar = IntArray(out.size)
            var lastStart = 0
            for ((pageIdx, segs) in out.withIndex()) {
                val first = segs.firstOrNull()
                if (first != null) lastStart = segStartChar[first]
                pageStartChar[pageIdx] = lastStart
            }
            Pagination(out, segTexts, segPara, paraSegStart, segPage, pageStartChar)
        }
        // a keys-change cancels this effect before this line can run, so a
        // stale measurement can never overwrite a fresher one
        pagination = computed
    }

    val pages: List<List<Int>> = pagination.pages
    pageCountState.intValue = pages.size
    val pagerState = rememberPagerState { pageCountState.intValue }

    // ===== read-only position derivation ==============================
    // The chapter is a pure LOOKUP from where the visible page starts. It is
    // never written, never fed back into pagination and never triggers a
    // scroll — so a page turn can only ever move by exactly one page.
    // The value is an EXACT char offset: the top of the measured page
    // (horizontal) or the first visible paragraph (vertical).
    val currentPageStartCharOffset: Int = run {
        val p = parsed ?: return@run 0
        if (settings.readingLayout == ReadingLayout.VERTICAL) {
            val idx = listState.firstVisibleItemIndex
                .coerceIn(0, (allParagraphs.size - 1).coerceAtLeast(0))
            p.paragraphCharOffsets.getOrNull(idx) ?: 0
        } else {
            val pg = pagerState.currentPage.coerceIn(0, pages.lastIndex.coerceAtLeast(0))
            // while the pager is still measuring fall back to the tracked
            // paragraph — a bookmark taken in that window stays paragraph-exact
            pagination.pageStartChar.getOrNull(pg)
                // mid-measure: the last known top of the visible page beats
                // the paragraph start (a paragraph can begin a page earlier)
                ?: exactChar.takeIf { it >= 0 }
                ?: (p.paragraphCharOffsets.getOrNull(paragraphIndex) ?: 0)
        }
    }
    val chapterIndex: Int = parsed?.chapterForCharOffset(currentPageStartCharOffset) ?: 0
    val chapter = parsed?.chapters?.getOrNull(chapterIndex)

    /**
     * Best char target for re-anchoring the CURRENT position: the exact top
     * of the visible page when known, else the start of the tracked
     * paragraph. Never a page index — those shift on every re-measure.
     */
    fun anchorChar(): Int =
        if (exactChar >= 0) exactChar
        else parsed?.paragraphCharOffsets?.getOrNull(paragraphIndex) ?: 0

    /**
     * Queues a scroll to an EXACT char offset. The offset is resolved into
     * a page/paragraph only by the scroll-apply effect once pagination
     * exists for a valid, non-zero viewport — a request made while the
     * pager is still measuring simply waits instead of landing on page 0.
     */
    fun requestScroll(targetChar: Int) {
        pendingCharScroll = targetChar
        scrollEpoch++
    }

    fun notifyUserPageChange() {
        userPageSeq++
        // every caller is a user-driven position change (turn, swipe, scrub,
        // bookmark jump) → schedule a progress save once it settles
        persistSeq++
    }

    /**
     * 1-based number of the CURRENT measured page that holds [charOffset]:
     * the page whose [startCharOffset, endCharOffset) range contains it —
     * an offset at or past the last page's start resolves to pages.size.
     * Computed live from the current pagination, so the bookmark list always
     * shows the page a jump will land on, never a stale paragraph-based
     * number. Without measured pages (vertical layout) it falls back to the
     * paragraph counter the page bar shows there.
     */
    fun pageNumberOf(charOffset: Int): Int {
        val p = parsed ?: return 1
        return if (settings.readingLayout == ReadingLayout.HORIZONTAL && pages.isNotEmpty()) {
            // same range semantics as a restore: the page whose
            // [startCharOffset, endCharOffset) holds the bookmark's offset
            pageForOffset(pagination.pageStartChar, charOffset, bookCharLength)
                .coerceIn(0, pages.lastIndex) + 1
        } else {
            indexForOffset(p.paragraphCharOffsets, charOffset) + 1
        }
    }

    /**
     * Turns exactly one page forward/back: a full page in the horizontal
     * layout, one screenful of paragraphs in the vertical one. It never
     * changes the chapter — the pages already run straight through chapter
     * boundaries, so at the very start/end of the book it simply stops
     * instead of jumping over (or back into) text.
     */
    fun turnPage(forward: Boolean) {
        if (settings.readingLayout == ReadingLayout.VERTICAL) {
            if (forward && !listState.canScrollForward) return
            if (!forward && !listState.canScrollBackward) return
            notifyUserPageChange()
            scope.launch {
                val info = listState.layoutInfo
                val viewport = (info.viewportEndOffset - info.viewportStartOffset)
                    .coerceAtLeast(1)
                val delta = if (forward) viewport.toFloat() else -viewport.toFloat()
                listState.scroll { scrollBy(delta) }
            }
        } else if (pages.isNotEmpty()) {
            val target = (pagerState.currentPage + if (forward) 1 else -1)
                .coerceIn(0, pages.lastIndex)
            if (target == pagerState.currentPage) return
            notifyUserPageChange()
            scope.launch {
                // instant — never animate a bar-driven page turn
                pagerState.scrollToPage(target)
                // keep the reading position in sync with the new page
                // (the page holds segment indices — map back to the paragraph)
                pages.getOrNull(target)?.firstOrNull()
                    ?.let { seg -> pagination.segPara.getOrNull(seg) }
                    ?.let { paragraphIndex = it }
            }
        }
    }

    // --- playback control ---
    // The voice walks the SAME unified paragraph list the pages are built
    // from, so it crosses chapter boundaries on its own — there is no
    // "advance to the next chapter" step left that could race a page turn.
    fun speakFrom(globalIndex: Int) {
        val list = allParagraphs
        if (list.isEmpty()) return
        tts.startReading(
            // strip invisible soft hyphens before the engine sees the
            // text — speech must always use the original clean words
            list.map { if ('\u00AD' in it) it.replace("\u00AD", "") else it },
            globalIndex,
            onParagraph = { paragraphIndex = it },
            onFinished = { playbackRequested = false }
        )
    }

    fun startPlayback(from: Int) {
        if (parsed == null || allParagraphs.isEmpty()) return
        ensureNotifyPermission()
        playbackRequested = true
        speakFrom(from.coerceIn(0, allParagraphs.lastIndex))
    }

    fun goToChapter(index: Int) {
        val p = parsed ?: return
        if (index !in 0 until totalChapters) return
        val resume = playbackRequested && (tts.isPlaying || tts.isPaused)
        tts.stopReading()
        playbackRequested = false
        // an explicit chapter jump only re-aims the scroll request — the
        // chapter index itself stays a read-only lookup on the page it lands.
        // The target is the chapter's exact char offset; the page holding it
        // is resolved only once pagination exists.
        val global = (p.chapterOffsets.getOrNull(index) ?: 0)
            .coerceIn(0, (allParagraphs.lastIndex).coerceAtLeast(0))
        paragraphIndex = global
        requestScroll(p.paragraphCharOffsets.getOrNull(global) ?: 0)
        persistSeq++ // a chapter jump is a user action → persist after landing
        if (resume) {
            playbackRequested = true
            speakFrom(global)
        }
    }

    fun goToBookmark(b: Bookmark) {
        val p = parsed ?: return
        notifyUserPageChange() // voice re-anchors + schedules the save
        // resolve by the bookmark's exact char offset once TextMeasurer has
        // finished measuring — that lands on the very page it was taken on.
        // Legacy bookmarks without one fall back to (chapter, paragraph).
        if (b.charOffset >= 0) {
            requestScroll(b.charOffset)
        } else {
            val ch = b.chapterIndex.coerceIn(0, (totalChapters - 1).coerceAtLeast(0))
            val global = ((p.chapterOffsets.getOrNull(ch) ?: 0) + b.paragraphIndex)
                .coerceIn(0, (allParagraphs.lastIndex).coerceAtLeast(0))
            paragraphIndex = global
            requestScroll(p.paragraphCharOffsets.getOrNull(global) ?: 0)
        }
    }

    fun onPlayPause() {
        when {
            tts.isPlaying -> tts.pause()
            tts.isPaused -> tts.resume()
            else -> startPlayback(paragraphIndex)
        }
    }

    /**
     * Previous/Next PARAGRAPH — the in-app player bar buttons and the
     * media notification's Skip Previous/Skip Next both land here, so the
     * two can never disagree. The voice's own position is the base while
     * it is active (playing or paused); when it is idle the visible
     * paragraph is. The controller stops the utterance at once and speaks
     * the target immediately when playing (only re-aims the position when
     * paused), and the visible page follows: automatically by the
     * follow-speaking effect while playing, by an explicit scroll request
     * when paused or idle. Clamped at both ends of the book.
     */
    fun skipParagraph(delta: Int) {
        val list = allParagraphs
        if (list.isEmpty()) return
        val running = tts.isPlaying || tts.isPaused
        val base = if (running) tts.currentParagraph else paragraphIndex
        val target = (base + delta).coerceIn(0, list.lastIndex)
        if (target == base) return // already at the book's first/last paragraph
        if (running) {
            if (delta > 0) tts.skipToNextParagraph() else tts.skipToPreviousParagraph()
        }
        paragraphIndex = target
        // while playing the follow effect flips pages for us; paused or
        // idle it never runs, so aim the view at the new paragraph here
        if (!tts.isPlaying) {
            requestScroll(parsed?.paragraphCharOffsets?.getOrNull(target) ?: 0)
        }
        persistSeq++ // a skip is a user-driven position change → save it
    }

    /**
     * Explicit close of the in-app voice player ("TTS bar"): stops the
     * voice completely and dismisses the media notification. Together
     * with leaving the reader (onDispose below) this is the ONLY place
     * the notification is ever removed — a pause never is.
     */
    fun closePlayer() {
        playbackRequested = false
        tts.stopReading()
        TtsMediaService.stop(context)
        showPlayer = false
    }

    /** Toggles the bookmark of the CURRENT page. Returns true if one now exists. */
    fun toggleBookmark(): Boolean {
        val p = parsed ?: return false
        // bookmarks keep their on-disk (chapter, paragraph) shape — convert
        // the global position at this boundary so older entries still match
        val ch = p.chapterForParagraph(paragraphIndex)
        val local = paragraphIndex - (p.chapterOffsets.getOrNull(ch) ?: 0)
        // ...and carry the exact char offset of the visible page, so the
        // jump resolves back to this very page after any re-measure
        return app.repository.toggleBookmark(
            bookId, ch, local.coerceAtLeast(0), currentPageStartCharOffset
        )
    }

    fun onParagraphClick(i: Int) {
        // only marks the tapped paragraph as current; the tap itself is
        // handled by the page-level tap zones (left/right = turn page,
        // middle = show/hide the bars)
        paragraphIndex = i
    }

    // --- load the book ---
    LaunchedEffect(bookId, reloadTick) {
        val m = meta ?: run {
            loadError = "Book not found"
            loading = false
            return@LaunchedEffect
        }
        loading = true
        loadError = null
        val result = withContext(Dispatchers.IO) { runCatching { app.repository.parseBook(m) } }
        result.fold(
            onSuccess = { parsed = it },
            onFailure = { loadError = it.message ?: "Failed to open book" }
        )
        loading = false
    }

    // --- restore saved position once parsed ---
    // The saved position is resolved to an EXACT char offset right away
    // (fresh saves carry one; legacy chapter/paragraph saves convert through
    // the paragraph table). Applying it is deferred to the scroll-apply
    // effect below, which waits for the TextMeasurer pagination — so an
    // early or half-measured page list can never land us on page 0.
    LaunchedEffect(parsed) {
        val p = parsed ?: return@LaunchedEffect
        val m = meta ?: return@LaunchedEffect
        positionRestored = false
        val saved = m.position.charOffset
        val target = if (saved >= 0) saved else {
            // legacy save: convert (chapter, paragraph) to its char offset,
            // clamped into the chapter so a stale save can't point past its end
            val ch = m.position.chapterIndex.coerceIn(0, (p.chapters.size - 1).coerceAtLeast(0))
            val start = p.chapterOffsets.getOrNull(ch) ?: 0
            val last = (p.chapters.getOrNull(ch)?.paragraphs?.size ?: 1) - 1
            val local = m.position.paragraphIndex.coerceIn(0, last.coerceAtLeast(0))
            val global = (start + local).coerceIn(0, (p.totalParagraphs - 1).coerceAtLeast(0))
            p.paragraphCharOffsets.getOrNull(global) ?: 0
        }
        exactChar = target
        requestScroll(target)
    }

    // --- apply scroll requests (works for both layouts) ---
    // `pages`, `loading` and the viewport are keys on purpose: a request
    // issued before the pager was measured (or while the book is still
    // loading) used to be silently dropped and the book opened on a random
    // page — now the effect re-runs the moment the TextMeasurer pagination
    // is complete for a valid, non-zero viewport, then resolves the
    // requested CHAR OFFSET into the page whose [start, end) range holds it.
    LaunchedEffect(
        pendingCharScroll, scrollEpoch, pages, loading, settledBoxSize,
        settings.readingLayout
    ) {
        val target = pendingCharScroll ?: return@LaunchedEffect
        val p = parsed ?: return@LaunchedEffect
        if (loading) return@LaunchedEffect // re-runs when loading flips off
        if (allParagraphs.isEmpty()) {
            // nothing to scroll to; accept the request so the position
            // saver is never blocked forever
            pendingCharScroll = null
            positionRestored = true
            return@LaunchedEffect
        }
        val totalChars = bookCharLength.coerceAtLeast(0)
        val t = target.coerceIn(0, totalChars)
        if (settings.readingLayout == ReadingLayout.VERTICAL) {
            // one screenful = the paragraph that holds the offset
            val para = indexForOffset(p.paragraphCharOffsets, t)
                .coerceIn(0, (allParagraphs.lastIndex).coerceAtLeast(0))
            paragraphIndex = para
            exactChar = p.paragraphCharOffsets.getOrNull(para) ?: t
            listState.scrollToItem(para)
        } else {
            // wait for the measured pages of the SETTLED, non-zero viewport
            if (settledBoxSize.width <= 0 || settledBoxSize.height <= 0 ||
                pages.isEmpty()
            ) {
                return@LaunchedEffect // keeps the request pending; re-runs on measure
            }
            // the page where savedCharOffset in page.startCharOffset until
            // page.endCharOffset — exact by construction, no drift possible
            val pg = pageForOffset(pagination.pageStartChar, t, bookCharLength)
            if (pg in pages.indices) {
                if (pg != pagerState.currentPage) pagerState.scrollToPage(pg)
                pages[pg].firstOrNull()
                    ?.let { pagination.segPara.getOrNull(it) }
                    ?.let { paragraphIndex = it }
                exactChar = pagination.pageStartChar.getOrNull(pg) ?: t
            }
        }
        pendingCharScroll = null
        positionRestored = true
    }

    // --- jump to the current position when the layout changes ---
    LaunchedEffect(settings.readingLayout) {
        if (parsed != null && !loading) {
            // a fresh layout starts at item/page 0 — gate the trackers until
            // the scroll lands so they can't overwrite your spot
            positionRestored = false
            requestScroll(anchorChar())
        }
    }

    // --- re-anchor when pagination is recomputed (viewport resize, font
    // family/size, line spacing, alignment change) — the pages are rebuilt
    // with the new metrics, so re-resolve the exact char offset we were
    // showing instead of falling back to page 0 ---
    LaunchedEffect(pagination) {
        if (parsed != null && positionRestored && !loading &&
            settings.readingLayout == ReadingLayout.HORIZONTAL && pages.isNotEmpty()
        ) {
            requestScroll(anchorChar())
        }
    }

    // --- progress persistence ----------------------------------------
    /**
     * Saves what the reader is ACTUALLY showing: the MIDPOINT char offset
     * of the visible page — strictly inside [start, end) and far from both
     * boundary indices (vertical: of the first visible paragraph). Gated on
     * a settled layout — never while loading, before the first restore,
     * while the pager is still measuring, or while a jump is still in
     * flight — so a half-built pagination can never overwrite a good save.
     */
    fun persistProgress() {
        val p = parsed ?: return
        if (!positionRestored || loading) return
        if (allParagraphs.isEmpty() || p.totalParagraphs <= 0) return
        val vertical = settings.readingLayout == ReadingLayout.VERTICAL
        if (vertical) {
            if (listState.layoutInfo.totalItemsCount == 0) return
        } else {
            if (settledBoxSize.width <= 0 || settledBoxSize.height <= 0 ||
                pages.isEmpty()
            ) return
            if (pendingCharScroll != null) return // a jump hasn't landed yet
        }
        val globalPara: Int
        val charOffset: Int
        if (vertical) {
            globalPara = listState.firstVisibleItemIndex
                .coerceIn(0, (allParagraphs.lastIndex).coerceAtLeast(0))
            charOffset = p.paragraphCharOffsets.getOrNull(globalPara) ?: 0
        } else {
            val pg = pagerState.currentPage.coerceIn(0, pages.lastIndex)
            globalPara = pages.getOrNull(pg)?.firstOrNull()
                ?.let { pagination.segPara.getOrNull(it) } ?: paragraphIndex
            val start = pagination.pageStartChar.getOrNull(pg)
                ?: (p.paragraphCharOffsets.getOrNull(globalPara) ?: 0)
            val end = pagination.pageStartChar.getOrNull(pg + 1) ?: bookCharLength
            // save the MIDPOINT of the page — strictly inside [start, end)
            // and far from both boundary indices, so the restore's
            // `start until end` containment can never resolve to the
            // neighbouring page (the 206 → 205 reopen shift)
            charOffset = (start + end) / 2
        }
        // the file keeps its (chapter, paragraph) shape for compatibility —
        // convert at the edge; the char offset is the authoritative value
        val ch = p.chapterForCharOffset(charOffset)
        val local = (globalPara - (p.chapterOffsets.getOrNull(ch) ?: 0)).coerceAtLeast(0)
        val percent = if (bookCharLength > 0) {
            (charOffset * 100 / bookCharLength).coerceIn(0, 100)
        } else {
            0
        }
        app.repository.savePosition(bookId, ReadingPosition(ch, local, percent, charOffset))
    }

    // Persist only after a USER-driven position change settles (page turn,
    // swipe, scrub, chapter/bookmark jump). persistSeq is never bumped by
    // composition, measuring or TTS follow-scrolls — those must not save —
    // and the wait below lets the turn/jump land first, so the save reads
    // the settled page instead of one mid-flight.
    LaunchedEffect(persistSeq) {
        if (persistSeq == 0) return@LaunchedEffect
        if (parsed == null || !positionRestored) return@LaunchedEffect
        var waited = 0
        while ((pendingCharScroll != null || pagerState.isScrollInProgress ||
            listState.isScrollInProgress) && waited < 1500
        ) {
            delay(50)
            waited += 50
        }
        delay(150) // let pagination/trackers land after the scroll
        persistProgress()
    }

    // Leaving the reader (back button, system back, navigation) flushes the
    // position immediately — covers "turned the page and left at once",
    // which the settle-based save above could otherwise miss.
    DisposableEffect(Unit) {
        onDispose { persistProgress() }
    }

    // --- dragging the bottom bar turns pages live (instant, no animation) ---
    LaunchedEffect(scrubTarget) {
        val target = scrubTarget ?: return@LaunchedEffect
        if (settings.readingLayout == ReadingLayout.VERTICAL) {
            if (target in allParagraphs.indices) listState.scrollToItem(target)
        } else if (pages.isNotEmpty()) {
            val pg = target.coerceIn(0, pages.lastIndex)
            if (pg != pagerState.currentPage) pagerState.scrollToPage(pg)
        }
    }

    // --- follow the speaking paragraph (scroll or flip pages) ---
    // Keyed on the VOICE's paragraph, not on the tracked position: a normal
    // page turn also writes `paragraphIndex`, and re-running here would drag
    // the view back to wherever the current paragraph starts and undo the
    // turn. It only scrolls when the spoken paragraph really is off-screen.
    LaunchedEffect(tts.currentParagraph, tts.isPlaying, settings.readingLayout, pages) {
        if (!tts.isPlaying || parsed == null || allParagraphs.isEmpty()) return@LaunchedEffect
        val spoken = tts.currentParagraph
        if (spoken !in allParagraphs.indices) return@LaunchedEffect
        if (settings.readingLayout == ReadingLayout.VERTICAL) {
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == spoken }
            if (!visible) listState.animateScrollToItem(spoken)
        } else if (pages.isNotEmpty()) {
            val onPage = pages.getOrNull(pagerState.currentPage)
                ?.any { pagination.segPara.getOrNull(it) == spoken } == true
            if (onPage) return@LaunchedEffect
            val seg = pagination.paraSegStart.getOrNull(spoken) ?: -1
            val pg = if (seg >= 0) pagination.segPage.getOrNull(seg) ?: -1 else -1
            if (pg in pages.indices && pg != pagerState.currentPage) {
                pagerState.animateScrollToPage(pg)
            }
        }
    }

    // --- voice follows the page you open: after the USER turns to another
    // page while reading, the voice restarts from that page's first
    // paragraph (programmatic TTS-follow scrolls don't bump userPageSeq, so
    // this never fights the follow animation) ---
    LaunchedEffect(
        userPageSeq, tts.isPlaying, tts.isPaused,
        allParagraphs, pages, settings.readingLayout
    ) {
        if (userPageSeq == 0 || allParagraphs.isEmpty() || parsed == null) return@LaunchedEffect
        if (!tts.isPlaying && !tts.isPaused) return@LaunchedEffect
        // wait for the scroll/page turn to settle (bounded, so a held finger
        // can't stall the voice)
        var waited = 0
        while ((listState.isScrollInProgress || pagerState.isScrollInProgress) && waited < 1500) {
            delay(50)
            waited += 50
        }
        delay(150)
        val vertical = settings.readingLayout == ReadingLayout.VERTICAL
        val pageFirst = if (vertical) {
            listState.firstVisibleItemIndex
        } else {
            val seg = pages.getOrNull(pagerState.currentPage)?.firstOrNull()
                ?: return@LaunchedEffect
            pagination.segPara.getOrNull(seg) ?: return@LaunchedEffect
        }
        if (pageFirst !in allParagraphs.indices) return@LaunchedEffect
        if (tts.isPaused) {
            // paused: drop the old anchor so Play starts on the opened page
            tts.stopReading()
            paragraphIndex = pageFirst
            return@LaunchedEffect
        }
        val onPage = if (vertical) {
            tts.currentParagraph == pageFirst ||
                tts.currentParagraph in pageFirst..(pageFirst + 2)
        } else {
            // the page stores segment indices — map them back to paragraphs
            pages.getOrNull(pagerState.currentPage)
                ?.any { pagination.segPara.getOrNull(it) == tts.currentParagraph } == true
        }
        if (!onPage) {
            playbackRequested = true
            speakFrom(pageFirst)
        }
    }

    // --- user scroll updates position when not speaking (vertical) ---
    LaunchedEffect(listState, allParagraphs, settings.readingLayout) {
        if (settings.readingLayout != ReadingLayout.VERTICAL) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }.collect { idx ->
            if (positionRestored && idx in allParagraphs.indices) {
                // exact char of the now-visible position — the re-anchor
                // target for layout switches, independent of page indices
                exactChar = parsed?.paragraphCharOffsets?.getOrNull(idx) ?: exactChar
                if (!tts.isPlaying && idx != paragraphIndex) {
                    paragraphIndex = idx
                    // the user scrolled (TTS follow-scrolls never get here
                    // while playing) → persist once the scroll settles
                    persistSeq++
                }
            }
        }
    }

    // --- page changes update position when not speaking (horizontal) ---
    LaunchedEffect(pagerState, pages, settings.readingLayout) {
        if (settings.readingLayout != ReadingLayout.HORIZONTAL) return@LaunchedEffect
        snapshotFlow { pagerState.currentPage }.collect { pg ->
            // exact char at the top of the now-visible page — saved and
            // re-anchored from here, never from the volatile page index
            if (positionRestored && pg in pages.indices) {
                exactChar = pagination.pageStartChar.getOrNull(pg) ?: exactChar
            }
            val first = pages.getOrNull(pg)?.firstOrNull()
                ?.let { pagination.segPara.getOrNull(it) }
            if (positionRestored && first != null &&
                !tts.isPlaying && first != paragraphIndex
            ) {
                paragraphIndex = first
            }
        }
    }

    // --- keep the page index valid if the page count shrinks ---
    // The pager is detached while out of range (composition guard below), so
    // this snap can never trigger a measure. It routes through the single
    // scroll-request pipeline: the latest request wins, so it can never fight
    // a pending chapter-turn request (which targets page 0 of the new chapter).
    LaunchedEffect(pages.size, settings.readingLayout) {
        if (settings.readingLayout == ReadingLayout.HORIZONTAL && pages.isNotEmpty() &&
            pagerState.currentPage >= pages.size
        ) {
            requestScroll(anchorChar())
        }
    }

    // --- keep TTS settings in sync ---
    LaunchedEffect(settings.langCode, settings.rate, settings.pitch, settings.voiceNames.toMap()) {
        tts.langCode = settings.langCode
        tts.rate = settings.rate
        tts.pitch = settings.pitch
        settings.voiceNames.forEach { (lang, name) -> tts.voiceNames[lang] = name }
    }

    // --- media notification: two-way sync with TtsMediaService ---
    // Compose → service: push title/chapter/progress/cover/playing and
    // start, refresh or stop the foreground service.
    val mediaTitle = parsed?.title ?: meta?.title ?: ""
    val mediaChapterName = chapterDisplayName(chapter?.title ?: "", chapterIndex)
    val mediaSubtitle = if (totalChapters > 1) {
        "${chapterIndex + 1}/$totalChapters · $mediaChapterName"
    } else {
        mediaChapterName
    }
    val mediaProgress = if (totalChapters > 1 && allParagraphs.isNotEmpty()) {
        "${(paragraphIndex * 100 / allParagraphs.size).coerceIn(0, 100)}%"
    } else {
        ""
    }

    // Service → Compose: the transport actions run on the main thread and
    // call straight into the reader's own TTS functions.
    SideEffect {
        TtsMediaBridge.onPlayPause = { onPlayPause() }
        // notification Skip Previous/Skip Next = paragraph steps, the very
        // same path the in-app player bar buttons use
        TtsMediaBridge.onPrevious = { skipParagraph(-1) }
        TtsMediaBridge.onNext = { skipParagraph(1) }
        TtsMediaBridge.onStop = {
            // notification Stop = PAUSE IN PLACE: the utterance stops but
            // book/chapter/paragraph all stay — Play (in the shade or in
            // the app) resumes from this exact paragraph
            if (tts.isPlaying) tts.pause()
        }
    }

    LaunchedEffect(
        tts.isPlaying, tts.isPaused, mediaTitle, mediaSubtitle,
        mediaProgress, coverBitmap
    ) {
        TtsMediaBridge.title = mediaTitle
        TtsMediaBridge.subtitle = mediaSubtitle
        TtsMediaBridge.progress = mediaProgress
        TtsMediaBridge.cover = coverBitmap
        TtsMediaBridge.playing = tts.isPlaying
        val active = tts.isPlaying || tts.isPaused
        when {
            // first play (or a fresh start after the in-app close) brings
            // the foreground service up
            active && TtsMediaBridge.service == null ->
                TtsMediaService.start(context)
            // already running: refresh in place — including after a pause
            // (notification Stop) or the end of the book, where the
            // player must STAY visible showing Play
            TtsMediaBridge.service != null ->
                TtsMediaService.update(context)
            // idle and no service: nothing to show
        }
        // Never dismissed from here: the player survives the notification
        // Stop (pause) and even a finished book. It is removed only by
        // the in-app close button or when the reader closes (onDispose).
    }

    // --- keep screen on while speaking ---
    val activity = context as? Activity
    DisposableEffect(tts.isPlaying) {
        val window = activity?.window
        if (tts.isPlaying) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    DisposableEffect(Unit) {
        onDispose {
            // leaving the reader kills the voice — the notification must
            // go with it, and no stale callbacks may outlive the screen
            TtsMediaBridge.clear()
            TtsMediaService.stop(context)
            tts.shutdown()
        }
    }

    // Bookmarks are stored as (chapter, paragraph). Project them into the
    // unified paragraph space once, so the read-only chapter lookup can never
    // desync a bookmark from the paragraph it marks.
    val bookmarkedGlobals = remember(meta?.bookmarks, parsed) {
        val p = parsed
        val list = meta?.bookmarks
        if (p == null || list == null) {
            emptySet<Int>()
        } else {
            list.mapNotNull { b ->
                val start = p.chapterOffsets.getOrNull(b.chapterIndex) ?: return@mapNotNull null
                start + b.paragraphIndex
            }.toHashSet()
        }
    }
    val bookmarkedNow = paragraphIndex in bookmarkedGlobals
    val speaking = tts.isPlaying || tts.isPaused

    // dominant language of the book text — the voice menu opens on it
    val bookLang = remember(parsed) {
        val p = parsed ?: return@remember "en"
        val sample = StringBuilder(4000)
        for (ch in p.chapters) {
            for (para in ch.paragraphs) {
                sample.append(para).append(' ')
                if (sample.length >= 4000) break
            }
            if (sample.length >= 4000) break
        }
        TtsController.detectLanguage(sample.toString())
    }

    @Composable
    fun renderParagraph(i: Int, text: String) {
        ParagraphItem(
            text = text,
            highlighted = tts.currentParagraph == i && (tts.isPlaying || tts.isPaused),
            bookmarked = i in bookmarkedGlobals,
            page = page,
            textStyle = paginatedStyle,
            onClick = { onParagraphClick(i) },
            // LONG-PRESS = toggle a bookmark for the CURRENT page (TTS
            // starts only from the top-bar play button and the player card).
            // No toast — the tick plus the top-bar icon switching between
            // filled and outlined is the confirmation.
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                toggleBookmark()
            }
        )
    }

    // --- UI ---
    // OVERLAY mode (default): the page always fills the screen and the bars
    // float on top of the text layer — hiding the chrome never reflows the
    // page, so the words don't jump when the UI disappears.
    // PINNED mode ("between bars"): both bars keep their layout space, the
    // text fits between them and the UI never hides.
    val pinned = settings.chromeMode == ChromeMode.PINNED
    val chromeOn = chromeVisible || pinned

    // top bar — ONE definition; placed either floating over the page
    // (overlay mode) or in the layout flow above the text (pinned mode)
    @Composable
    fun topBarContent(modifier: Modifier) {
        TopAppBar(
            modifier = modifier,
            // Pinned mode: the bar sits inside the Scaffold-padded column,
            // which already carries the status-bar inset — applying the
            // default window insets again would double it and drop the bar
            // below its fullscreen position. Overlay mode floats the bar
            // outside the padded column, so it keeps the defaults there.
            windowInsets = if (pinned) {
                WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)
            } else {
                TopAppBarDefaults.windowInsets
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            title = {
                Column {
                    Text(
                        parsed?.title ?: meta?.title ?: "",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (totalChapters > 1 && parsed != null) {
                        Text(
                            "${chapterIndex + 1}/$totalChapters \u00B7 ${chapter?.title ?: ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            actions = {
                IconButton(onClick = { showChapters = true }, enabled = parsed != null) {
                    Icon(Icons.Filled.FormatListNumbered, contentDescription = "Chapters")
                }
                // voice player opens as a popup from this icon
                Box {
                    IconButton(
                        onClick = { showPlayer = true },
                        enabled = parsed != null && allParagraphs.isNotEmpty() &&
                            tts.initialized && tts.engineAvailable
                    ) {
                        Icon(
                            if (speaking) Icons.Filled.Pause
                            else Icons.Filled.RecordVoiceOver,
                            contentDescription = "Voice player",
                            tint = if (speaking) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    VoicePlayerPopup(
                        expanded = showPlayer,
                        onDismiss = { showPlayer = false },
                        chapterIndex = chapterIndex,
                        totalChapters = totalChapters,
                        chapterTitle = chapter?.title ?: "",
                        isPlaying = tts.isPlaying,
                        isPaused = tts.isPaused,
                        ttsReady = tts.initialized && tts.engineAvailable,
                        tts = tts,
                        settings = settings,
                        bookLang = bookLang,
                        onPlayPause = ::onPlayPause,
                        onSkipPrevious = { skipParagraph(-1) },
                        onSkipNext = { skipParagraph(1) },
                        onClose = ::closePlayer
                    )
                }
                // tap = open the bookmark list (the chapters sheet opens
                // with its bookmarks section on top); the icon itself still
                // shows whether the current page is bookmarked
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clickable(
                            enabled = parsed != null,
                            onClickLabel = "Open bookmark list",
                            onClick = { showBookmarks = true }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (bookmarkedNow) Icons.Filled.Bookmark
                        else Icons.Filled.BookmarkBorder,
                        contentDescription = "Bookmark",
                        tint = if (bookmarkedNow) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings")
                }
            }
        )
    }

    // bottom page bar — ONE definition; the modifier decides where it goes
    // (floating at the bottom of the page, or in the flow under the text)
    @Composable
    fun pageBarContent(modifier: Modifier) {
        val verticalLayout = settings.readingLayout == ReadingLayout.VERTICAL
        // pages (and vertical paragraph indices) span the whole book now, so
        // the counter and the slider describe the same continuous run of pages
        val totalPages = if (verticalLayout) allParagraphs.size else pages.size
        if (totalPages > 0) {
            val scrubIndex = scrubTarget
            val currentRaw = when {
                scrubIndex != null -> scrubIndex
                verticalLayout -> paragraphIndex
                else -> (pagerState.currentPage +
                    pagerState.currentPageOffsetFraction + 0.5f).toInt()
            }
            val shown = (currentRaw + 1).coerceIn(1, totalPages)
            // whole-book progress (based on paragraph position in the
            // book), so the percent keeps growing across chapters
            val overall = run {
                val p = parsed
                if (p == null || p.totalParagraphs <= 0) {
                    0f
                } else {
                    val paraPos = if (verticalLayout) currentRaw
                    else pages.getOrNull(currentRaw)?.firstOrNull()
                        ?.let { pagination.segPara.getOrNull(it) } ?: paragraphIndex
                    // already a global paragraph index — no chapter offset left
                    paraPos.coerceIn(0, p.totalParagraphs) /
                        p.totalParagraphs.toFloat()
                }
            }
            val livePosition = if (verticalLayout) {
                paragraphIndex.toFloat()
            } else {
                pagerState.currentPage + pagerState.currentPageOffsetFraction
            }
            val barPosition = (scrubIndex?.toFloat() ?: livePosition)
                .coerceIn(0f, (totalPages - 1).coerceAtLeast(0).toFloat())
            PageBar(
                label = "Page $shown/$totalPages",
                percent = (overall * 100).toInt(),
                reading = tts.isPlaying,
                paused = tts.isPaused,
                position = barPosition,
                pageCount = totalPages,
                onPrev = { turnPage(forward = false) },
                onNext = { turnPage(forward = true) },
                onScrub = { v -> scrubTarget = v.roundToInt() },
                onScrubFinished = {
                    scrubTarget = null
                    notifyUserPageChange()
                },
                modifier = modifier
            )
        }
    }

    Scaffold(
        topBar = { }
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                // the whole content area (including pinned bars' backdrop)
                // wears the page color, so both modes look seamless
                .background(page.background)
                .padding(padding)
        ) {
            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (parsed == null) "Opening book\u2026" else "Reloading\u2026",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (loadError != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            loadError ?: "Error",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { reloadTick++ }) { Text("Try again") }
                    }
                }
            } else if (parsed != null) {
                // pinned mode: the bar takes layout space so the text
                // always sits between the two bars
                if (pinned) {
                    topBarContent(Modifier.fillMaxWidth())
                }
                if (tts.initialized && !tts.engineAvailable) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            "No TTS engine found. Install Google Text-to-speech and download English/Russian voices.",
                            Modifier.padding(16.dp, 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(page.background)
                        .onSizeChanged { boxSize = it }
                        // taps are handled inside the gesture loop below: the
                        // left/right third of the page turns it, the middle
                        // third shows/hides the chrome (overlay mode only)
                        // over-dragging past the very first/last page of the
                        // BOOK is a no-op — pages already run through chapter
                        // boundaries, so there is no edge left to cross
                        .pointerInput(Unit) {
                            val slop = viewConfiguration.touchSlop
                            while (true) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    // ignore gestures that start on the bottom page bar
                                    val barTop = size.height - 66.dp.toPx()
                                    val onBar = down.position.y > barTop &&
                                        down.position.x > 36.dp.toPx() &&
                                        down.position.x < size.width - 36.dp.toPx()
                                    // in overlay mode the top bar floats over the
                                    // page: taps under it belong to the bar
                                    // (pinned mode's bar sits above the page, so
                                    // its taps are normal page taps)
                                    val pinnedNow =
                                        settings.chromeMode == ChromeMode.PINNED
                                    val overTopBar = !pinnedNow && chromeVisible &&
                                        down.position.y < 64.dp.toPx()
                                    val horizontal =
                                        settings.readingLayout == ReadingLayout.HORIZONTAL
                                    // decide at gesture start: only over-drags
                                    // that BEGIN on the very first/last page
                                    // count as an edge over-drag
                                    val atEnd = if (horizontal) {
                                        // pageCountState is a stable holder:
                                        // this pointerInput(Unit) block runs
                                        // once, so it must read live state
                                        pageCountState.intValue > 0 &&
                                            pagerState.currentPage >=
                                            pageCountState.intValue - 1
                                    } else {
                                        !listState.canScrollForward
                                    }
                                    val atStart = if (horizontal) {
                                        pagerState.currentPage <= 0
                                    } else {
                                        !listState.canScrollBackward
                                    }
                                    var fwd = 0f
                                    var bwd = 0f
                                    var triggered = false
                                    var dragged = false
                                    var movedX = 0f
                                    var movedY = 0f
                                    var tapUpAt = -1L
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.find { it.id == down.id }
                                        if (change == null) break
                                        if (!change.pressed) {
                                            tapUpAt = change.uptimeMillis
                                            break
                                        }
                                        val d = change.position - change.previousPosition
                                        // any real drag of the page itself = the user
                                        // opened another page (bar drags are excluded —
                                        // the scrub bar reports separately)
                                        if (!onBar && scrubTarget == null) {
                                            movedX += abs(d.x)
                                            movedY += abs(d.y)
                                            if (!dragged && (movedX > slop || movedY > slop)) {
                                                dragged = true
                                            }
                                        }
                                        if (onBar || triggered || scrubTarget != null) continue
                                        if (atEnd) {
                                            fwd += if (horizontal) -d.x else -d.y
                                            if (fwd < 0f) fwd = 0f
                                        }
                                        if (atStart) {
                                            bwd += if (horizontal) d.x else d.y
                                            if (bwd < 0f) bwd = 0f
                                        }
                                        if (fwd > slop) {
                                            triggered = true
                                            turnPage(forward = true)
                                        } else if (bwd > slop) {
                                            triggered = true
                                            turnPage(forward = false)
                                        }
                                    }
                                    if (dragged && !triggered) {
                                        // page turned by hand → the voice re-anchors
                                        // (a real page change already notified
                                        //  inside turnPage)
                                        notifyUserPageChange()
                                    } else if (!dragged && !triggered && tapUpAt >= 0 &&
                                        tapUpAt - down.uptimeMillis <
                                            viewConfiguration.longPressTimeoutMillis &&
                                        !onBar && !overTopBar && scrubTarget == null
                                    ) {
                                        // TAP: the left/right third of the page turns
                                        // it, the middle third toggles the bars
                                        // (fullscreen mode only — pinned bars stay)
                                        val third = size.width / 3f
                                        when {
                                            down.position.x < third ->
                                                turnPage(forward = false)
                                            down.position.x > 2f * third ->
                                                turnPage(forward = true)
                                            settings.chromeMode == ChromeMode.OVERLAY ->
                                                chromeVisible = !chromeVisible
                                        }
                                    }
                                }
                            }
                        }
                ) {
                    if (settings.readingLayout == ReadingLayout.VERTICAL) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(allParagraphs) { i, text ->
                                // hyphenation comes from the shared text
                                // style (Hyphens.Auto), so both layouts
                                // render the raw paragraph unchanged
                                renderParagraph(i, text)
                            }
                            item { Spacer(Modifier.height(24.dp)) }
                        }
                    } else if (pages.isNotEmpty() &&
                        pagerState.currentPage in pages.indices
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                            key = { it }
                        ) { pageIndex ->
                            val indices = pages.getOrNull(pageIndex).orEmpty()
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                indices.forEach { seg ->
                                    val text = pagination.segTexts.getOrNull(seg)
                                        ?: return@forEach
                                    val para = pagination.segPara.getOrNull(seg)
                                        ?: return@forEach
                                    renderParagraph(para, text)
                                }
                                Spacer(Modifier.height(24.dp))
                            }
                        }
                    } else if (pages.isNotEmpty()) {
                        // TRANSIENT: the page count just shrank below the
                        // pager's position (chapter switch / bigger text).
                        // Measuring the pager in this state throws
                        // IndexOutOfBoundsException in PagerMeasure, so show
                        // an empty page for this frame — the clamp effect
                        // above snaps the position back immediately.
                        Box(Modifier.fillMaxSize())
                    } else {
                        // the pages are still being measured on the
                        // background dispatcher — lightweight centered
                        // indicator until the pagination swaps in
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "Measuring pages…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Page bar — floats at the BOTTOM of the reading area
                    // (overlay mode); pinned mode puts it in the layout flow
                    // under the text instead
                    if (chromeOn && !pinned) {
                        pageBarContent(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(start = 48.dp, top = 0.dp, end = 48.dp, bottom = 10.dp)
                        )
                    }
                }
                // pinned mode: the bar sits in the layout flow under the
                // text, so the page always fits between the two bars
                if (pinned && chromeOn) {
                    pageBarContent(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 48.dp, top = 4.dp, end = 48.dp, bottom = 10.dp)
                    )
                }
            }
        }

        // overlay mode: the chrome floats ON TOP of the text layer
        // (topmost in this box), so hiding it never reflows the page
        if (chromeOn && !pinned) {
            topBarContent(Modifier.align(Alignment.TopCenter).zIndex(1f))
        }
        }
    }

    if (showChapters) {
        val p = parsed
        if (p != null) {
            ChaptersSheet(
                parsed = p,
                current = chapterIndex,
                currentPageCount = if (settings.readingLayout == ReadingLayout.VERTICAL) {
                    // no measured pages in the vertical layout — show how
                    // many paragraphs the chapter holds instead
                    p.chapters.getOrNull(chapterIndex)?.paragraphs?.size ?: 0
                } else {
                    chapterPageCount(p, chapterIndex, pagination, pages)
                },
                onSelect = { i ->
                    showChapters = false
                    goToChapter(i)
                },
                onDismiss = { showChapters = false }
            )
        }
    }

    if (showBookmarks) {
        val p = parsed
        if (p != null) {
            BookmarksSheet(
                parsed = p,
                bookmarks = meta?.bookmarks ?: emptyList(),
                pageNumberOf = { pageNumberOf(it) },
                onSelect = { b ->
                    showBookmarks = false
                    goToBookmark(b)
                },
                onDismiss = { showBookmarks = false }
            )
        }
    }

    SettingsSheet(
        settings = settings,
        visible = showSettings,
        onDismiss = { showSettings = false }
    )
}

/**
 * One measured layout for the horizontal pager. Paragraphs taller than a
 * page are split into segments, so `pages` holds segment indices:
 * [segPara] maps every segment back to its original (whole-book) paragraph
 * (TTS highlight, bookmarks, saved position), [paraSegStart] maps a
 * paragraph to its first segment (voice/scroll page lookups) and [segPage]
 * maps a segment back to the page it sits on (O(1) re-anchoring).
 */
private class Pagination(
    val pages: List<List<Int>>,
    val segTexts: List<String>,
    val segPara: List<Int>,
    val paraSegStart: IntArray,
    val segPage: IntArray,
    // exact char offset (in the original, unhyphenated book text) of the
    // first character of each page — the coordinate system saved positions
    // and bookmarks are stored and restored in
    val pageStartChar: IntArray
) {
    companion object {
        val EMPTY = Pagination(
            emptyList(), emptyList(), emptyList(), IntArray(0), IntArray(0), IntArray(0)
        )
    }
}

/**
 * How many measured pages the given chapter spans in the unified page list:
 * from the page holding its first paragraph to the page before the next
 * chapter begins. O(1) — opening the chapter sheet never has to measure the
 * whole book (that used to stall the reader).
 */
private fun chapterPageCount(
    parsed: ParsedBook,
    chapter: Int,
    pagination: Pagination,
    pages: List<List<Int>>
): Int {
    if (pages.isEmpty()) return 0
    val start = parsed.chapterOffsets.getOrNull(chapter) ?: return 0
    val firstSeg = pagination.paraSegStart.getOrNull(start) ?: return 0
    val firstPage = pagination.segPage.getOrNull(firstSeg) ?: return 0
    if (firstPage !in pages.indices) return 0
    val boundary = if (chapter + 1 < parsed.chapters.size) {
        val nextSeg = pagination.paraSegStart.getOrNull(parsed.chapterOffsets[chapter + 1])
        nextSeg?.let { pagination.segPage.getOrNull(it) }
    } else {
        null
    }
    val lastPage = (boundary ?: (pages.lastIndex + 1)) - 1
    return (lastPage - firstPage + 1).coerceIn(1, pages.size)
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ParagraphItem(
    text: String,
    highlighted: Boolean,
    bookmarked: Boolean,
    page: PageColors,
    textStyle: TextStyle,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(
                    if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                    else Color.Transparent,
                    RoundedCornerShape(8.dp)
                )
                // no ripple flash on tap — the tap itself is handled by the
                // page-level tap zones (left/right = turn page, middle = bars)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick
                )
                .padding(horizontal = 16.dp, vertical = 7.dp)
        ) {
            Text(
                text,
                style = textStyle,
                color = page.text
            )
        }

        // bookmark mark in the LEFT MARGIN — it must add no height, or the
        // paginator would re-measure the chapter and the page under the
        // reader would jump every time a bookmark is toggled
        if (bookmarked) {
            Icon(
                Icons.Filled.Bookmark,
                contentDescription = "Bookmarked",
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 1.dp)
                    .size(14.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/**
 * Bottom page bar — ONE compact row: chevron, counter, scrub slider, chevron.
 * Drag (or tap) the slider left/right to turn pages; chevrons step one page.
 */
@Composable
private fun PageBar(
    label: String,
    percent: Int,
    reading: Boolean,
    paused: Boolean,
    position: Float,
    pageCount: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        // translucent Material You surface — the page shows through
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
        tonalElevation = 0.dp,
        shadowElevation = 3.dp
    ) {
        Row(
            Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IndicatorArrow(Icons.Filled.ChevronLeft, "Previous page", onPrev)
            if (reading) {
                Box(
                    Modifier
                        .size(7.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                if (paused) "$label \u00B7 Paused" else "$label \u00B7 $percent%",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (paused) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (pageCount > 1) {
                Slider(
                    value = position,
                    onValueChange = onScrub,
                    onValueChangeFinished = onScrubFinished,
                    valueRange = 0f..(pageCount - 1).toFloat(),
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp, end = 4.dp)
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            IndicatorArrow(Icons.Filled.ChevronRight, "Next page", onNext)
        }
    }
}

/** Small chevron button embedded in the bottom page bar. */
@Composable
private fun IndicatorArrow(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** The voice player — a popup anchored to the top-bar read-aloud icon. */
@Composable
private fun VoicePlayerPopup(
    expanded: Boolean,
    onDismiss: () -> Unit,
    chapterIndex: Int,
    totalChapters: Int,
    chapterTitle: String,
    isPlaying: Boolean,
    isPaused: Boolean,
    ttsReady: Boolean,
    tts: TtsController,
    settings: AppSettings,
    bookLang: String,
    onPlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onClose: () -> Unit
) {
    var voiceMenu by remember { mutableStateOf(false) }
    var speedMenu by remember { mutableStateOf(false) }
    var toneMenu by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (!expanded) {
            voiceMenu = false
            speedMenu = false
            toneMenu = false
        }
    }
    // the voice list opens on the book's language unless one is forced
    val activeLang = if (settings.langCode == "auto") bookLang else settings.langCode
    val voices = tts.voicesFor(activeLang)
    val selectedName = settings.voiceNames[activeLang]
        ?.takeIf { n -> voices.any { it.name == n } }
        ?: voices.firstOrNull()?.name
        ?: ""

    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Column(
            Modifier
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .width(280.dp)
        ) {
            Text(
                if (isPaused) "Paused"
                else if (isPlaying) "Reading\u2026"
                else "Voice player",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(2.dp))
            // nameless books (Neuromancer etc.) show "Chapter N"; when that
            // equals the counter, don't print it twice
            val chName = chapterDisplayName(chapterTitle, chapterIndex)
            Text(
                if (chName.equals("Chapter ${chapterIndex + 1}", ignoreCase = true)) {
                    "Ch. ${chapterIndex + 1}/$totalChapters"
                } else {
                    "Ch. ${chapterIndex + 1}/$totalChapters \u00B7 $chName"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // paragraph steps — the same path the media notification's
                // Skip Previous/Skip Next buttons take
                IconButton(
                    onClick = onSkipPrevious,
                    enabled = ttsReady,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "Previous paragraph"
                    )
                }
                FilledIconButton(
                    onClick = onPlayPause,
                    enabled = ttsReady,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play"
                    )
                }
                IconButton(
                    onClick = onSkipNext,
                    enabled = ttsReady,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "Next paragraph"
                    )
                }
                // explicit close: full stop + the media notification goes
                // (the only in-app dismissal path besides leaving the book)
                IconButton(
                    onClick = onClose,
                    enabled = ttsReady,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Stop reading and close player"
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // left tile: voice selection for the book's language
                Box(Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = {
                            tts.refreshVoices()
                            voiceMenu = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Filled.RecordVoiceOver,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            voices.find { it.name == selectedName }?.label ?: "Voice",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DropdownMenu(
                        expanded = voiceMenu,
                        onDismissRequest = { voiceMenu = false },
                        modifier = Modifier.width(264.dp)
                    ) {
                        // language row: Auto + every popular language that has voices
                        val langs = (tts.availableLangs + bookLang).distinct()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = settings.langCode == "auto",
                                onClick = { settings.langCode = "auto" },
                                label = { Text("Auto") }
                            )
                            langs.forEach { code ->
                                FilterChip(
                                    selected = settings.langCode == code,
                                    onClick = { settings.langCode = code },
                                    label = {
                                        // Ukrainian is shown as UA (its country
                                        // code), not the ISO language code UK
                                        Text(if (code == "uk") "UA" else code.uppercase())
                                    }
                                )
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        if (voices.isEmpty()) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "No ${
                                            if (activeLang == "uk") "UA"
                                            else activeLang.uppercase()
                                        } voices on this device"
                                    )
                                },
                                onClick = { voiceMenu = false }
                            )
                        }
                        // only the top voices of the chosen language — short list
                        voices.forEach { v ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        v.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    if (v.name == selectedName) {
                                        Icon(Icons.Filled.Check, contentDescription = null)
                                    } else {
                                        Spacer(Modifier.size(24.dp))
                                    }
                                },
                                onClick = {
                                    tts.voiceNames[activeLang] = v.name
                                    settings.setVoiceName(activeLang, v.name)
                                    voiceMenu = false
                                }
                            )
                        }
                    }
                }
                // right tile: speech speed
                Box {
                    OutlinedButton(onClick = { speedMenu = true }) {
                        Text(
                            rateLabel(settings.rate),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                    DropdownMenu(
                        expanded = speedMenu,
                        onDismissRequest = { speedMenu = false }
                    ) {
                        SPEEDS.forEach { r ->
                            DropdownMenuItem(
                                text = { Text(rateLabel(r)) },
                                leadingIcon = {
                                    if (abs(r - settings.rate) < 0.01f) {
                                        Icon(Icons.Filled.Check, contentDescription = null)
                                    } else {
                                        Spacer(Modifier.size(24.dp))
                                    }
                                },
                                onClick = {
                                    settings.rate = r
                                    tts.rate = r
                                    speedMenu = false
                                }
                            )
                        }
                    }
                }
                // right tile: voice tone (pitch) — deep to high
                Box {
                    OutlinedButton(onClick = { toneMenu = true }) {
                        Text(
                            "\u266A ${toneLabel(settings.pitch)}",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                    DropdownMenu(
                        expanded = toneMenu,
                        onDismissRequest = { toneMenu = false }
                    ) {
                        Text(
                            "Tone",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TONES.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(toneLabel(p)) },
                                leadingIcon = {
                                    if (abs(p - settings.pitch) < 0.01f) {
                                        Icon(Icons.Filled.Check, contentDescription = null)
                                    } else {
                                        Spacer(Modifier.size(24.dp))
                                    }
                                },
                                onClick = {
                                    settings.pitch = p
                                    tts.pitch = p
                                    toneMenu = false
                                }
                            )
                        }
                    }
                }
            }
            if (!ttsReady) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "No TTS engine available",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/** Speech-speed options shown in the player popup. */
private val SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

/** Voice-tone (pitch) options: 0.5 = deep, 1.0 = normal, 2.0 = high. */
private val TONES = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

private fun rateLabel(rate: Float): String =
    if (rate % 1f == 0f) "${rate.toInt()}\u00D7" else "$rate\u00D7"

private fun toneLabel(pitch: Float): String =
    if (pitch % 1f == 0f) "${pitch.toInt()}\u00D7" else "$pitch\u00D7"
