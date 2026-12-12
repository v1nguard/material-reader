package com.voicereader.tts

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * A single voice. [label] is the short display name used in menus, e.g.
 * "ru female voice 1" — language + guessed gender + a per-gender number.
 */
data class TtsVoice(
    val name: String,
    val locale: Locale,
    val quality: Int,
    val network: Boolean,
    /** "female" / "male" / null when the engine doesn't say. */
    val gender: String? = null,
    /** 1-based number within its language+gender group. */
    val index: Int = 0,
    internal val raw: Voice? = null
) {
    val label: String
        get() {
            // "ru voice 1" / "ua voice 2" — no gender in the name
            // (Ukrainian is shown as ua, not the ISO code uk)
            val lang = if (locale.language == "uk") "ua" else locale.language
            return "$lang voice $index"
        }
}

class TtsController(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null

    var initialized by mutableStateOf(false)
        private set
    var engineAvailable by mutableStateOf(true)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isPaused by mutableStateOf(false)
        private set
    var currentParagraph by mutableStateOf(-1)
        private set

    /** Voices grouped by language code, popular languages first, top voices only. */
    var voicesByLang: Map<String, List<TtsVoice>> by mutableStateOf(emptyMap())
        private set

    /** "auto" = detect per paragraph, or a language code like "en" / "ru" / "es". */
    var langCode by mutableStateOf("auto")

    /** Chosen voice per language code ("" = first/best available). */
    val voiceNames = mutableStateMapOf<String, String>()

    var rate by mutableStateOf(1.0f)

    /** Voice tone (pitch) applied before each utterance. */
    var pitch by mutableStateOf(1.0f)

    /** Language codes available on this device, in popularity order. */
    val availableLangs: List<String>
        get() = voicesByLang.keys.toList()

    fun voicesFor(lang: String): List<TtsVoice> = voicesByLang[lang] ?: emptyList()

    private var paragraphs: List<String> = emptyList()
    private var onParagraph: ((Int) -> Unit)? = null
    private var onFinished: (() -> Unit)? = null
    private var active = false
    private var pendingSpeak = false
    private var lastUtteranceId: String? = null
    private var consecutiveErrors = 0

    /**
     * Mid-paragraph resume point: the char offset inside
     * [currentParagraph] where the next speak() must start. Defaults to
     * 0 for a freshly entered paragraph, advances via
     * [UtteranceProgressListener.onRangeStart] while speaking, and is
     * kept across pause/stop. It is reset only when the paragraph
     * finishes naturally or the user steps to another paragraph.
     */
    var currentCharOffset by mutableStateOf(0)
        private set

    /**
     * Offset the CURRENT utterance was started from. The engine reports
     * [onRangeStart] positions relative to the text passed to speak() —
     * which on a resume is only the paragraph's tail — so the
     * paragraph-absolute position is `utteranceBaseOffset + start`.
     */
    private var utteranceBaseOffset = 0

    /** Bumped per speak(): ids stay unique even when the very same
     *  paragraph is re-spoken, so a late callback from a stopped
     *  utterance can never be mistaken for this one finishing. */
    private var utteranceSeq = 0

    init {
        tts = TextToSpeech(appContext, this)
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS || tts == null) {
            engineAvailable = false
            initialized = true
            return
        }
        tts?.setOnUtteranceProgressListener(utteranceListener)
        refreshVoices()
        initialized = true
        if (pendingSpeak && active) {
            pendingSpeak = false
            speakFrom(currentParagraph.coerceAtLeast(0))
        }
    }

    fun refreshVoices() {
        val t = tts ?: return
        val all = runCatching { t.voices }.getOrNull()
        voicesByLang = if (all.isNullOrEmpty()) {
            val langs = runCatching { t.availableLanguages }.getOrNull() ?: emptySet()
            POPULAR_LANGS.mapNotNull { code ->
                val list = withExtras(
                    langs.filter { it.language == code }
                        .map { TtsVoice("", it, Voice.QUALITY_NORMAL, false) }
                        .sortedBy { it.locale.toString() }
                )
                list.takeIf { it.isNotEmpty() }?.let { code to number(list) }
            }.toMap()
        } else {
            POPULAR_LANGS.mapNotNull { code ->
                val list = withExtras(
                    all.filter { it.locale.language == code }
                        .map { it.toModel() }
                        .sortedWith(
                            compareByDescending<TtsVoice> { it.quality }
                                .thenBy { it.network }
                                .thenBy { it.name }
                        )
                )
                list.takeIf { it.isNotEmpty() }?.let { code to number(list) }
            }.toMap()
        }
    }

    /**
     * The previous top-5 by preference (unchanged), then up to
     * [EXTRA_MALES] male voices that aren't already in it — so positions
     * 6/7 are guaranteed male picks without disturbing the base list.
     * One speaker showing up under several tiers (Standard-A / Wavenet-A
     * / Neural2-A) counts once, so no two entries sound identical.
     */
    private fun withExtras(sorted: List<TtsVoice>): List<TtsVoice> {
        val base = sorted.take(VOICE_LIMIT)
        val seen = base.map { speakerKey(it.name) }.toMutableSet()
        val extra = ArrayList<TtsVoice>(EXTRA_MALES)
        for (v in sorted) {
            if (extra.size >= EXTRA_MALES) break
            if (guessGender(v.name) != "male") continue
            if (!seen.add(speakerKey(v.name))) continue
            extra += v
        }
        return base + extra
    }

    /**
     * One speaker = locale + letter across tiers: "en-us-standard-a" and
     * "en-us-wavenet-a" collapse to "en-us-a". Non-letter voices keep
     * their full (lowercased) name as the key.
     */
    private fun speakerKey(name: String): String {
        val parts = name.lowercase(Locale.ROOT).split('-')
        val last = parts.lastOrNull() ?: return ""
        val prev = parts.getOrNull(parts.size - 2) ?: ""
        return if (last.length == 1 && parts.size >= 3 && prev in LETTER_TIERS) {
            parts[0] + "-" + parts[1] + "-" + last
        } else {
            parts.joinToString("-")
        }
    }

    /** Sequential numbering for display; gender stays on the model only
     *  for the male top-up in [withExtras]. */
    private fun number(list: List<TtsVoice>): List<TtsVoice> =
        list.mapIndexed { i, v -> v.copy(gender = guessGender(v.name), index = i + 1) }

    private fun Voice.toModel() = TtsVoice(
        name = name,
        locale = locale,
        quality = quality,
        network = isNetworkConnectionRequired,
        raw = this
    )

    fun startReading(
        items: List<String>,
        fromIndex: Int,
        onParagraph: (Int) -> Unit,
        onFinished: () -> Unit
    ) {
        paragraphs = items
        this.onParagraph = onParagraph
        this.onFinished = onFinished
        active = true
        isPaused = false
        isPlaying = true
        consecutiveErrors = 0
        val start = fromIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        // Restarting the VERY paragraph we stopped in (pause→Play, close→Play)
        // carries its saved mid-paragraph offset over; any other target
        // begins that paragraph fresh.
        if (start != currentParagraph) currentCharOffset = 0
        currentParagraph = start
        if (initialized && engineAvailable) {
            pendingSpeak = false
            speakFrom(start)
        } else {
            pendingSpeak = true
        }
    }

    fun pause() {
        if (!active || isPaused) return
        // TextToSpeech has no pause(): stop playback and remember the
        // position — currentParagraph AND currentCharOffset both survive
        // (the id is dropped first so the stop can't clear them), and
        // resume() continues at the exact word where it stopped.
        lastUtteranceId = null
        runCatching { tts?.stop() }
        isPaused = true
        isPlaying = false
    }

    fun resume() {
        if (!active || !isPaused) return
        isPaused = false
        isPlaying = true
        speakFrom(currentParagraph)
    }

    /**
     * Skips ONE paragraph forward: the current utterance is stopped at
     * once, the new paragraph starts speaking immediately when the voice
     * was playing — when paused (or never started) only the position
     * moves. The index is clamped to the paragraph list, which runs
     * straight through chapter boundaries, so a skip at the very end of
     * the book is a no-op. Returns the paragraph now current.
     */
    fun skipToNextParagraph(): Int = skipParagraph(+1)

    /** Like [skipToNextParagraph], one paragraph back. */
    fun skipToPreviousParagraph(): Int = skipParagraph(-1)

    private fun skipParagraph(delta: Int): Int {
        if (paragraphs.isEmpty()) return currentParagraph
        val wasSpeaking = active && isPlaying
        val target = (currentParagraph + delta).coerceIn(0, paragraphs.lastIndex)
        if (target == currentParagraph) return currentParagraph // already at an end
        // silence the old utterance NOW and drop its id, so a late onDone
        // from it can never advance us past the skip
        lastUtteranceId = null
        runCatching { tts?.stop() }
        currentParagraph = target
        currentCharOffset = 0 // a paragraph step starts the new one at its top
        onParagraph?.invoke(target)
        if (wasSpeaking) speakIndex(target) // QUEUE_FLUSH → starts right away
        return target
    }

    fun stopReading() {
        active = false
        pendingSpeak = false
        isPlaying = false
        isPaused = false
        lastUtteranceId = null
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        active = false
        isPlaying = false
        val t = tts
        tts = null
        if (t != null) {
            runCatching { t.stop() }
            runCatching { t.shutdown() }
        }
    }

    private fun speakFrom(startIndex: Int) {
        var i = startIndex
        while (i < paragraphs.size && paragraphs[i].isBlank()) i++
        if (i >= paragraphs.size) {
            finish()
            return
        }
        speakIndex(i)
    }

    private fun speakIndex(index: Int) {
        val t = tts ?: return
        if (!active) return
        if (index >= paragraphs.size) {
            finish()
            return
        }
        // Re-speaking the paragraph we paused/stopped in → carry the saved
        // mid-paragraph offset; entering it from anywhere else (advance,
        // skip, another chapter/page) starts it at the top.
        val savedOffset = if (index == currentParagraph) currentCharOffset else 0
        currentParagraph = index
        onParagraph?.invoke(index)
        val full = paragraphs.getOrNull(index) ?: ""
        if (full.isBlank()) {
            speakFrom(index + 1)
            return
        }
        val base = savedOffset.coerceIn(0, full.length)
        currentCharOffset = base // the resume point from now on
        utteranceBaseOffset = base // onRangeStart positions build on it
        // speak ONLY the tail — the exact position where playback stopped
        val text = full.substring(base)
        if (text.isBlank()) {
            // saved position sits at the very end → the paragraph is done
            currentCharOffset = 0
            speakFrom(index + 1)
            return
        }
        applyVoiceFor(t, full) // detect language on the whole paragraph
        runCatching { t.setSpeechRate(rate) }
        runCatching { t.setPitch(pitch) }
        // unique per attempt — a late onDone/onError from a stopped
        // utterance must never match this one (same paragraph, new try)
        val id = "para_${index}_${utteranceSeq++}"
        lastUtteranceId = id
        runCatching {
            t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
        }.onFailure {
            // engine refused; try skipping ahead
            handler.post { if (active) speakFrom(index + 1) }
        }
    }

    private fun applyVoiceFor(t: TextToSpeech, text: String) {
        val lang = if (langCode != "auto") langCode else detectLanguage(text)
        val list = voicesFor(lang)
        val chosen = voiceNames[lang]
            ?.let { sel -> list.find { it.name == sel && it.name.isNotEmpty() } }
            ?: list.firstOrNull()
        try {
            when {
                chosen?.raw != null -> t.voice = chosen.raw
                chosen != null -> t.language = chosen.locale
                else -> t.language = Locale(lang)
            }
        } catch (_: Exception) {
            runCatching { t.language = Locale(lang) }
        }
    }

    private fun finish() {
        active = false
        pendingSpeak = false
        isPlaying = false
        isPaused = false
        lastUtteranceId = null
        val cb = onFinished
        onFinished = null
        cb?.invoke()
    }

    private fun onUtteranceDone(id: String?) {
        // A manually stopped/paused utterance nulls lastUtteranceId first,
        // so its late onDone never gets here and never clears the offset.
        if (!active || id != lastUtteranceId) return
        consecutiveErrors = 0
        // NATURAL completion → the paragraph was spoken to its end, so any
        // later entry into it (or the next paragraph) starts fresh
        currentCharOffset = 0
        speakFrom(currentParagraph + 1)
    }

    private fun onUtteranceError(id: String?) {
        if (!active || id != lastUtteranceId) return
        consecutiveErrors++
        if (consecutiveErrors >= 3) {
            finish()
        } else {
            speakFrom(currentParagraph + 1)
        }
    }

    private val utteranceListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        /**
         * API 26+: the engine reports which chunk it is speaking right
         * now — this is our live mid-paragraph position. `start` is
         * relative to the text passed to speak(), which on a resume is
         * only the paragraph's tail, so the paragraph-absolute offset is
         * `utteranceBaseOffset + start`. Callbacks from a stopped
         * utterance (id no longer current) are ignored — a pause must
         * never move or clear the saved offset.
         */
        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            if (utteranceId == null || utteranceId != lastUtteranceId) return
            handler.post {
                if (!active || utteranceId != lastUtteranceId) return@post
                currentCharOffset = utteranceBaseOffset + start
            }
        }

        override fun onDone(utteranceId: String?) {
            handler.post { onUtteranceDone(utteranceId) }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            handler.post { onUtteranceError(utteranceId) }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            handler.post { onUtteranceError(utteranceId) }
        }
    }

    companion object {
        /**
         * Languages offered in the voice menu, most popular first.
         * Covers every post-Soviet country's languages: ru, uk, kk (already
         * above) plus be, uz, ky, tg, tk, ka, hy, az, lt, lv, et — plus
         * ro for Moldova.
         */
        private val POPULAR_LANGS = listOf(
            "en", "ru", "es", "fr", "de", "it", "pt", "hi", "ar", "tr",
            "zh", "ja", "ko", "id", "pl", "nl", "sv", "vi", "th", "uk",
            "kk", "be", "uz", "ky", "tg", "tk", "ka", "hy", "az",
            "lt", "lv", "et", "ro",
            "cs", "el", "fi", "da", "no", "hu"
        )

        /** Base list: the previous top-5 by preference, best first. */
        private const val VOICE_LIMIT = 5

        /** Male voices appended after the base — positions 6 and 7. */
        private const val EXTRA_MALES = 2

        private val FEMALE_NAMES = setOf(
            "anna", "alena", "milena", "marina", "irina", "natasha", "karen",
            "zira", "hazel", "fiona", "allison", "samantha", "victoria",
            "joanna", "catherine", "susan", "sara", "sarah", "ava", "mia",
            "emma", "alice", "heather", "tiffany", "linda", "yulia", "svetlana"
        )
        private val MALE_NAMES = setOf(
            "guy", "david", "mark", "fred", "thomas", "joey", "russell",
            "daniel", "james", "george", "yuri", "alex", "max", "brian",
            "justin", "matthew", "liam", "noah", "william", "arthur", "anton"
        )

        /**
         * Best-effort gender guess from the voice name — engines don't expose
         * gender in the TTS API. Returns "female" / "male" or null.
         *
         * Google letter voices are resolved per tier + locale from the
         * official voice list: the tiers genuinely differ (es-ES-Standard-F
         * is female but es-ES-Neural2-F is male), so a single global
         * letter mapping is wrong — that's what mislabeled voices before.
         */
        internal fun guessGender(name: String): String? {
            if (name.isBlank()) return null
            val n = name.lowercase(Locale.ROOT)
            if ("female" in n || "feminine" in n || "woman" in n || "girl" in n) return "female"
            if ("male" in n || "masculine" in n) return "male"
            val tokens = n.split('-', '_', ' ', '.')
            if (tokens.any { it in FEMALE_NAMES }) return "female"
            if (tokens.any { it in MALE_NAMES }) return "male"
            // gender suffixes like "x-ruf" / "x-rum" local voices
            if (tokens.any { it.length in 2..4 && it.endsWith("f") }) return "female"
            if (tokens.any { it.length in 2..4 && it.endsWith("m") }) return "male"
            val last = tokens.lastOrNull() ?: ""
            // Chirp3-HD constellation voices — one fixed gender per name
            if ("chirp3-hd" in n) {
                CHIRP3_GENDER[last]?.let { return if (it == "F") "female" else "male" }
            }
            // Chirp-HD letter voices are locale-independent: d, f, o
            if ("chirp-hd" in n) {
                return when (last) {
                    "d" -> "male"
                    "f", "o" -> "female"
                    else -> null
                }
            }
            // Standard / Wavenet / Neural2 letter voices, per locale
            if (last.length == 1 && parts3(tokens)) {
                val series = tokens[tokens.size - 2]
                val row = LETTER_GENDER[series]?.get(tokens[0] + "-" + tokens[1])
                if (row != null && last[0] in 'a'..'h') {
                    return when (row[last[0] - 'a']) {
                        'F' -> "female"
                        'M' -> "male"
                        else -> null
                    }
                }
            }
            return null
        }

        private fun parts3(tokens: List<String>) = tokens.size >= 3

        /** Tiers whose trailing single letter denotes the speaker slot. */
        private val LETTER_TIERS = setOf(
            "standard", "wavenet", "neural2", "chirp", "hd", "news", "studio"
        )

        /**
         * Gender per letter a..h, keyed by tier then locale ("F"/"M",
         * "?" = not offered). Extracted from Google's official voice list;
         * each tier is conflict-free on its own.
         */
        private val LETTER_GENDER = mapOf(
            "standard" to mapOf(
                "af-za" to "F???????", "ar-xa" to "FMMF????", "bg-bg" to "?F??????",
                "bn-in" to "FMFM????", "ca-es" to "?F??????", "cmn-cn" to "FMMF????",
                "cmn-tw" to "FMM?????", "cs-cz" to "?F??????", "da-dk" to "?????FM?",
                "de-de" to "??????FM", "el-gr" to "?F??????", "en-au" to "FMFM????",
                "en-gb" to "FMFM?F??", "en-in" to "FMMFFM??", "en-us" to "MMFMFFFF",
                "es-es" to "????MFMF", "es-us" to "FMM?????", "et-ee" to "M???????",
                "eu-es" to "?F??????", "fi-fi" to "?F??????", "fil-ph" to "FFMM????",
                "fr-ca" to "FMFM????", "fr-fr" to "?????FM?", "gl-es" to "?F??????",
                "gu-in" to "FMFM????", "he-il" to "FMFM????", "hi-in" to "FMMFFM??",
                "hu-hu" to "?F??????", "id-id" to "FMMF????", "is-is" to "?F??????",
                "it-it" to "????FM??", "ja-jp" to "FFMM????", "kn-in" to "FMFM????",
                "ko-kr" to "FFMM????", "lt-lt" to "?M??????", "lv-lv" to "?M??????",
                "ml-in" to "FMFM????", "mr-in" to "FMF?????", "ms-my" to "FMFM????",
                "nb-no" to "?????FM?", "nl-be" to "??FM????", "nl-nl" to "?????FM?",
                "pa-in" to "FMFM????", "pl-pl" to "?????FM?", "pt-br" to "FMFFM???",
                "pt-pt" to "????FM??", "ro-ro" to "?F??????", "ru-ru" to "FMFMF???",
                "sk-sk" to "?F??????", "sr-rs" to "?F??????", "sv-se" to "FFFMMFM?",
                "ta-in" to "FMFM????", "te-in" to "FMFM????", "th-th" to "F???????",
                "tr-tr" to "FMFFM???", "uk-ua" to "?F??????", "ur-in" to "FM??????",
                "vi-vn" to "FMFM????", "yue-hk" to "FMFM????"
            ),
            "wavenet" to mapOf(
                "ar-xa" to "FMMF????", "bn-in" to "FMFM????", "cmn-cn" to "FMMF????",
                "cmn-tw" to "FMM?????", "cs-cz" to "?F??????", "da-dk" to "?????FM?",
                "de-de" to "??????FM", "el-gr" to "?F??????", "en-au" to "FMFM????",
                "en-gb" to "FMFM?F??", "en-in" to "FMMFFM??", "en-us" to "MMFMFFFF",
                "es-es" to "????MFMF", "es-us" to "FMM?????", "fi-fi" to "?F??????",
                "fil-ph" to "FFMM????", "fr-ca" to "FMFM????", "fr-fr" to "?????FM?",
                "gu-in" to "FMFM????", "he-il" to "FMFM????", "hi-in" to "FMMFFM??",
                "hu-hu" to "?F??????", "id-id" to "FMMF????", "it-it" to "????FM??",
                "ja-jp" to "FFMM????", "kn-in" to "FMFM????", "ko-kr" to "FFMM????",
                "ml-in" to "FMFM????", "mr-in" to "FMF?????", "ms-my" to "FMFM????",
                "nb-no" to "?????FM?", "nl-be" to "??FM????", "nl-nl" to "?????FM?",
                "pa-in" to "FMFM????", "pl-pl" to "?????FM?", "pt-br" to "FMFFM???",
                "pt-pt" to "????FM??", "ro-ro" to "?F??????", "ru-ru" to "FMFMF???",
                "sk-sk" to "?F??????", "sv-se" to "FFFMMFM?", "ta-in" to "FMFM????",
                "tr-tr" to "FMFFM???", "uk-ua" to "?F??????", "ur-in" to "FM??????",
                "vi-vn" to "FMFM????"
            ),
            "neural2" to mapOf(
                "da-dk" to "?????F??", "de-de" to "??????FM", "en-au" to "FMFM????",
                "en-gb" to "FMFM?F??", "en-in" to "FMMF????", "en-us" to "M?FMFFFF",
                "es-es" to "F???FMMF", "es-us" to "FMM?????", "fil-ph" to "F??M????",
                "fr-ca" to "FMFM????", "fr-fr" to "?????FM?", "hi-in" to "FMMF????",
                "it-it" to "F???FM??", "ja-jp" to "?FMM????", "ko-kr" to "FFM?????",
                "pt-br" to "FMF?????", "th-th" to "??F?????", "vi-vn" to "F??M????"
            )
        )

        /** Chirp3-HD constellation voices — fixed genders, all locales. */
        private val CHIRP3_GENDER = mapOf(
            "achernar" to "F", "achird" to "M", "algenib" to "M", "algieba" to "M",
            "alnilam" to "M", "aoede" to "F", "autonoe" to "F", "callirrhoe" to "F",
            "charon" to "M", "despina" to "F", "enceladus" to "M", "erinome" to "F",
            "fenrir" to "M", "gacrux" to "F", "iapetus" to "M", "kore" to "F",
            "laomedeia" to "F", "leda" to "F", "orus" to "M", "puck" to "M",
            "pulcherrima" to "F", "rasalgethi" to "M", "sadachbia" to "M",
            "sadaltager" to "M", "schedar" to "M", "sulafat" to "F",
            "umbriel" to "M", "vindemiatrix" to "F", "zephyr" to "F",
            "zubenelgenubi" to "M"
        )

        /**
         * Detects the dominant language of a text from its script — works for
         * Russian, Arabic, Hindi, Chinese, Japanese, Korean, else English.
         */
        fun detectLanguage(text: String): String {
            var lat = 0
            var cyr = 0
            var arab = 0
            var deva = 0
            var kana = 0
            var hang = 0
            var han = 0
            for (ch in text) {
                when {
                    ch in 'a'..'z' || ch in 'A'..'Z' -> lat++
                    ch in '\u0400'..'\u04FF' -> cyr++
                    ch in '\u0600'..'\u06FF' -> arab++
                    ch in '\u0900'..'\u097F' -> deva++
                    ch in '\u3040'..'\u30FF' -> kana++
                    ch in '\uAC00'..'\uD7AF' -> hang++
                    ch in '\u4E00'..'\u9FFF' -> han++
                }
            }
            // order matters: kana beats han (Japanese), first max wins ties
            val counts = linkedMapOf(
                "ja" to kana, "ko" to hang, "ru" to cyr, "ar" to arab,
                "hi" to deva, "zh" to han, "en" to lat
            )
            return counts.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key ?: "en"
        }
    }
}
