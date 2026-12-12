package com.voicereader.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ThemeMode { SYSTEM, LIGHT, DARK, SEPIA }

/** Accent/color-scheme presets. DYNAMIC = Material You wallpaper colors. */
enum class ColorPreset { DYNAMIC, INDIGO, GREEN, TEAL, ORANGE, ROSE, MONO }

/** Reader page background/text colors (independent of app theme). AUTO follows the app theme. */
enum class PagePreset { AUTO, WHITE, SEPIA, GRAY, DARK }

/** Reading font families. */
enum class FontPreset { DEFAULT, SERIF, LORA, MONO }

/** Horizontal alignment of paragraphs in the reader. JUSTIFY = flush both edges (book look). */
enum class ParagraphAlign { LEFT, CENTER, RIGHT, JUSTIFY }

/** Reader layout: classic vertical scroll or horizontal pages. */
enum class ReadingLayout { VERTICAL, HORIZONTAL }

/** How the reader bars (top bar + page bar) relate to the text:
 *  OVERLAY floats them on top of the page and can hide them for a full-screen
 *  page; PINNED gives them layout space so the text always sits between the
 *  two bars and the UI never hides. */
enum class ChromeMode { OVERLAY, PINNED }

/** Reader text color override. AUTO uses the page color preset's text color. */
enum class TextColor { AUTO, BLACK, DARK_GRAY, GRAY, WHITE, BROWN }

class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private val _themeMode = mutableStateOf(
        runCatching { ThemeMode.valueOf(prefs.getString("themeMode", ThemeMode.SYSTEM.name)!!) }
            .getOrDefault(ThemeMode.SYSTEM)
    )
    var themeMode: ThemeMode
        get() = _themeMode.value
        set(value) {
            _themeMode.value = value
            prefs.edit().putString("themeMode", value.name).apply()
        }

    private val _dynamicColor = mutableStateOf(prefs.getBoolean("dynamicColor", true))
    var dynamicColor: Boolean
        get() = _dynamicColor.value
        set(value) {
            _dynamicColor.value = value
            prefs.edit().putBoolean("dynamicColor", value).apply()
        }

    private val _textSize = mutableStateOf(prefs.getFloat("textSize", 18f).coerceIn(12f, 34f))
    var textSize: Float
        get() = _textSize.value
        set(value) {
            _textSize.value = value.coerceIn(12f, 34f)
            prefs.edit().putFloat("textSize", _textSize.value).apply()
        }

    private val _lineSpacing = mutableStateOf(prefs.getFloat("lineSpacing", 1.45f).coerceIn(1.0f, 2.5f))
    var lineSpacing: Float
        get() = _lineSpacing.value
        set(value) {
            _lineSpacing.value = value.coerceIn(1.0f, 2.5f)
            prefs.edit().putFloat("lineSpacing", _lineSpacing.value).apply()
        }

    /** "auto" = detect per paragraph, or a forced language code ("en", "ru", "es"...). */
    private val _langCode = mutableStateOf(prefs.getString("langCode", "auto") ?: "auto")
    var langCode: String
        get() = _langCode.value
        set(value) {
            _langCode.value = value
            prefs.edit().putString("langCode", value).apply()
        }

    /** Chosen voice name per language code, persisted as "voice_<lang>". */
    val voiceNames = mutableStateMapOf<String, String>().apply {
        for ((key, value) in prefs.all) {
            if (key.startsWith("voice_") && value is String) {
                put(key.removePrefix("voice_"), value)
            }
        }
        // migrate the old single-language selections
        if (isEmpty()) {
            (prefs.getString("voiceEn", "") ?: "").takeIf { it.isNotBlank() }
                ?.let { put("en", it) }
            (prefs.getString("voiceRu", "") ?: "").takeIf { it.isNotBlank() }
                ?.let { put("ru", it) }
        }
    }

    fun setVoiceName(lang: String, name: String) {
        voiceNames[lang] = name
        prefs.edit().putString("voice_$lang", name).apply()
    }

    private val _rate = mutableStateOf(prefs.getFloat("rate", 1.0f).coerceIn(0.5f, 2.0f))
    var rate: Float
        get() = _rate.value
        set(value) {
            _rate.value = value.coerceIn(0.5f, 2.0f)
            prefs.edit().putFloat("rate", _rate.value).apply()
        }

    /** Voice tone (pitch): 0.5 = deep, 1.0 = normal, 2.0 = high. */
    private val _pitch = mutableStateOf(prefs.getFloat("pitch", 1.0f).coerceIn(0.5f, 2.0f))
    var pitch: Float
        get() = _pitch.value
        set(value) {
            _pitch.value = value.coerceIn(0.5f, 2.0f)
            prefs.edit().putFloat("pitch", _pitch.value).apply()
        }

    private val _colorPreset = mutableStateOf(
        runCatching { ColorPreset.valueOf(prefs.getString("colorPreset", ColorPreset.DYNAMIC.name)!!) }
            .getOrDefault(ColorPreset.DYNAMIC)
    )
    var colorPreset: ColorPreset
        get() = _colorPreset.value
        set(value) {
            _colorPreset.value = value
            prefs.edit().putString("colorPreset", value.name).apply()
        }

    private val _pagePreset = mutableStateOf(
        runCatching { PagePreset.valueOf(prefs.getString("pagePreset", PagePreset.AUTO.name)!!) }
            .getOrDefault(PagePreset.AUTO)
    )
    var pagePreset: PagePreset
        get() = _pagePreset.value
        set(value) {
            _pagePreset.value = value
            prefs.edit().putString("pagePreset", value.name).apply()
        }

    private val _textColor = mutableStateOf(
        runCatching { TextColor.valueOf(prefs.getString("textColor", TextColor.AUTO.name)!!) }
            .getOrDefault(TextColor.AUTO)
    )
    var textColor: TextColor
        get() = _textColor.value
        set(value) {
            _textColor.value = value
            prefs.edit().putString("textColor", value.name).apply()
        }

    private val _fontPreset = mutableStateOf(
        runCatching { FontPreset.valueOf(prefs.getString("fontPreset", FontPreset.LORA.name)!!) }
            .getOrDefault(FontPreset.LORA)
    )
    var fontPreset: FontPreset
        get() = _fontPreset.value
        set(value) {
            _fontPreset.value = value
            prefs.edit().putString("fontPreset", value.name).apply()
        }

    private val _paragraphAlign = mutableStateOf(
        runCatching {
            ParagraphAlign.valueOf(
                prefs.getString("paragraphAlign", ParagraphAlign.JUSTIFY.name)!!
            )
        }.getOrDefault(ParagraphAlign.JUSTIFY)
    )
    var paragraphAlign: ParagraphAlign
        get() = _paragraphAlign.value
        set(value) {
            _paragraphAlign.value = value
            prefs.edit().putString("paragraphAlign", value.name).apply()
        }

    /**
     * Word hyphenation at line ends, driven by the reader's Hyphenation
     * switch. On = the platform's native hyphenation (Hyphens.Auto +
     * LineBreak.Paragraph), off = words are never broken. Default on.
     */
    private val _hyphenationEnabled = mutableStateOf(
        prefs.getBoolean("hyphenationEnabled", true)
    )
    var hyphenationEnabled: Boolean
        get() = _hyphenationEnabled.value
        set(value) {
            _hyphenationEnabled.value = value
            prefs.edit().putBoolean("hyphenationEnabled", value).apply()
        }

    private val _readingLayout = mutableStateOf(
        runCatching { ReadingLayout.valueOf(prefs.getString("readingLayout", ReadingLayout.HORIZONTAL.name)!!) }
            .getOrDefault(ReadingLayout.HORIZONTAL)
    )
    var readingLayout: ReadingLayout
        get() = _readingLayout.value
        set(value) {
            _readingLayout.value = value
            prefs.edit().putString("readingLayout", value.name).apply()
        }

    private val _chromeMode = mutableStateOf(
        runCatching { ChromeMode.valueOf(prefs.getString("chromeMode", ChromeMode.PINNED.name)!!) }
            .getOrDefault(ChromeMode.PINNED)
    )
    var chromeMode: ChromeMode
        get() = _chromeMode.value
        set(value) {
            _chromeMode.value = value
            prefs.edit().putString("chromeMode", value.name).apply()
        }

    /**
     * Persisted URI of the books folder picked with OpenDocumentTree
     * (null = never chosen). The read grant is taken with
     * takePersistableUriPermission when the folder is picked, so the
     * library can re-scan this folder on later launches to pick up newly
     * added files without asking the user to choose it again.
     */
    private val _booksFolderUri = mutableStateOf(prefs.getString("booksFolderUri", null))
    var booksFolderUri: String?
        get() = _booksFolderUri.value
        set(value) {
            _booksFolderUri.value = value
            prefs.edit().putString("booksFolderUri", value).apply()
        }

}
