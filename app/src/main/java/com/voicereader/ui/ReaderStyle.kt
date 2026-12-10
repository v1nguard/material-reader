package com.voicereader.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.ColorScheme
import com.voicereader.R
import com.voicereader.data.FontPreset
import com.voicereader.data.PagePreset

/** Reading font family for the chosen preset. */
fun fontFamilyFor(preset: FontPreset): FontFamily = when (preset) {
    FontPreset.DEFAULT -> FontFamily.Default
    FontPreset.SERIF -> FontFamily.Serif
    FontPreset.LORA -> FontFamily(Font(R.font.lora_regular))
    FontPreset.MONO -> FontFamily.Monospace
}

data class PageColors(
    val background: Color,
    val text: Color,
    val muted: Color
)

/** Reader page background/text colors. AUTO follows the app theme/color preset. */
fun pageColorsFor(preset: PagePreset, scheme: ColorScheme): PageColors = when (preset) {
    PagePreset.AUTO -> PageColors(
        background = scheme.background,
        text = scheme.onBackground,
        muted = scheme.onSurfaceVariant
    )
    PagePreset.WHITE -> PageColors(
        background = Color(0xFFFFFFFF),
        text = Color(0xFF1A1A1A),
        muted = Color(0xFF5E5E5E)
    )
    PagePreset.SEPIA -> PageColors(
        background = Color(0xFFF4ECD8),
        text = Color(0xFF3E2C1E),
        muted = Color(0xFF6B5744)
    )
    PagePreset.GRAY -> PageColors(
        background = Color(0xFFDCDCDC),
        text = Color(0xFF1F1F1F),
        muted = Color(0xFF555555)
    )
    PagePreset.DARK -> PageColors(
        background = Color(0xFF121212),
        text = Color(0xFFDDDDDD),
        muted = Color(0xFF8E8E8E)
    )
}
