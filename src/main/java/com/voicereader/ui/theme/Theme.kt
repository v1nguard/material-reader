package com.voicereader.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.voicereader.data.ColorPreset
import com.voicereader.data.ThemeMode

/** Blends two colors: result leans toward [over] by [amount]. */
private fun tint(base: Color, over: Color, amount: Float): Color = Color(
    red = base.red + (over.red - base.red) * amount,
    green = base.green + (over.green - base.green) * amount,
    blue = base.blue + (over.blue - base.blue) * amount
)

private val SepiaColors = lightColorScheme(
    primary = Color(0xFF6D4C41),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD7CCC8),
    onPrimaryContainer = Color(0xFF3E2723),
    secondary = Color(0xFF8D6E63),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF4ECD8),
    onBackground = Color(0xFF3E2C1E),
    surface = Color(0xFFF4ECD8),
    onSurface = Color(0xFF3E2723),
    surfaceVariant = Color(0xFFEADFC5),
    onSurfaceVariant = Color(0xFF5B4636),
    outline = Color(0xFF8A7561),
    surfaceContainerLow = Color(0xFFEFE5CE),
    surfaceContainer = Color(0xFFEDE1C8),
    surfaceContainerHigh = Color(0xFFE7DBC2),
    surfaceContainerHighest = Color(0xFFE0D4B0)
)

private data class Accent(
    val light: Color,
    val onLight: Color,
    val container: Color,
    val onContainer: Color
)

private fun accent(preset: ColorPreset): Accent = when (preset) {
    ColorPreset.INDIGO -> Accent(Color(0xFF3F51B5), Color.White, Color(0xFFDDE0FF), Color(0xFF00105C))
    ColorPreset.GREEN -> Accent(Color(0xFF2E7D32), Color.White, Color(0xFFC8F7C5), Color(0xFF00220B))
    ColorPreset.TEAL -> Accent(Color(0xFF00695C), Color.White, Color(0xFFB2F2EB), Color(0xFF00201B))
    ColorPreset.ORANGE -> Accent(Color(0xFFB85000), Color.White, Color(0xFFFFDBC8), Color(0xFF2C1600))
    ColorPreset.ROSE -> Accent(Color(0xFFB81D5B), Color.White, Color(0xFFFFD9E2), Color(0xFF3E0021))
    ColorPreset.MONO -> Accent(Color(0xFF4A4A4A), Color.White, Color(0xFFE4E4E4), Color(0xFF121212))
    // DYNAMIC without wallpaper support falls back to indigo
    ColorPreset.DYNAMIC -> Accent(Color(0xFF3F51B5), Color.White, Color(0xFFDDE0FF), Color(0xFF00105C))
}

/**
 * A COMPLETE Material 3 color scheme for the preset — every role (background,
 * surfaces, cards, sheets, outlines, text) is tinted, not just the accents.
 */
private fun schemeFor(preset: ColorPreset, dark: Boolean): ColorScheme {
    val a = accent(preset)
    if (!dark) {
        val bg = tint(Color.White, a.light, 0.05f)
        val onBg = tint(Color(0xFF1C1B1F), a.light, 0.12f)
        return lightColorScheme(
            primary = a.light,
            onPrimary = a.onLight,
            primaryContainer = a.container,
            onPrimaryContainer = a.onContainer,
            secondary = tint(a.light, Color(0xFF6B6B6B), 0.35f),
            onSecondary = a.onLight,
            secondaryContainer = a.container,
            onSecondaryContainer = a.onContainer,
            tertiary = a.light,
            onTertiary = a.onLight,
            tertiaryContainer = a.container,
            onTertiaryContainer = a.onContainer,
            background = bg,
            onBackground = onBg,
            surface = bg,
            onSurface = onBg,
            surfaceVariant = tint(Color.White, a.light, 0.12f),
            onSurfaceVariant = tint(Color(0xFF49454F), a.light, 0.18f),
            outline = tint(Color(0xFF79747E), a.light, 0.18f),
            outlineVariant = tint(Color(0xFFCAC4D0), a.light, 0.25f),
            surfaceContainerLowest = tint(Color.White, a.light, 0.02f),
            surfaceContainerLow = tint(Color.White, a.light, 0.06f),
            surfaceContainer = tint(Color.White, a.light, 0.09f),
            surfaceContainerHigh = tint(Color.White, a.light, 0.13f),
            surfaceContainerHighest = tint(Color.White, a.light, 0.18f),
            error = Color(0xFFB3261E),
            onError = Color.White
        )
    } else {
        val bg = tint(Color(0xFF101013), a.light, 0.08f)
        val onBg = tint(Color(0xFFE6E1E5), a.light, 0.08f)
        return darkColorScheme(
            primary = a.container,
            onPrimary = a.onContainer,
            primaryContainer = a.light,
            onPrimaryContainer = a.onLight,
            secondary = tint(a.container, Color(0xFFCCCCCC), 0.30f),
            onSecondary = a.onContainer,
            secondaryContainer = tint(a.light, Color(0xFF000000), 0.25f),
            onSecondaryContainer = a.onLight,
            tertiary = a.container,
            onTertiary = a.onContainer,
            tertiaryContainer = a.light,
            onTertiaryContainer = a.onLight,
            background = bg,
            onBackground = onBg,
            surface = bg,
            onSurface = onBg,
            surfaceVariant = tint(Color(0xFF1D1B20), a.light, 0.14f),
            onSurfaceVariant = tint(Color(0xFFCAC4CF), a.light, 0.10f),
            outline = tint(Color(0xFF938F99), a.light, 0.15f),
            outlineVariant = tint(Color(0xFF49454F), a.light, 0.25f),
            surfaceContainerLowest = tint(Color(0xFF0D0D10), a.light, 0.06f),
            surfaceContainerLow = tint(Color(0xFF1D1B20), a.light, 0.10f),
            surfaceContainer = tint(Color(0xFF211F26), a.light, 0.12f),
            surfaceContainerHigh = tint(Color(0xFF2B2930), a.light, 0.14f),
            surfaceContainerHighest = tint(Color(0xFF36343B), a.light, 0.16f),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410)
        )
    }
}

@Composable
fun VoiceReaderTheme(
    mode: ThemeMode,
    colorPreset: ColorPreset,
    dynamicColor: Boolean,
    content: @Composable () -> Unit
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SEPIA -> false
    }
    val context = LocalContext.current
    val colorScheme = when {
        mode == ThemeMode.SEPIA -> SepiaColors
        colorPreset == ColorPreset.DYNAMIC && dynamicColor &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> schemeFor(colorPreset, dark)
    }
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
