package com.voicereader.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.voicereader.data.AppSettings
import com.voicereader.data.ColorPreset
import com.voicereader.data.FontPreset
import com.voicereader.data.PagePreset
import com.voicereader.data.ParagraphAlign
import com.voicereader.data.ChromeMode
import com.voicereader.data.ReadingLayout
import com.voicereader.data.ThemeMode
import com.voicereader.data.TextColor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Settings as a fixed-height overlay (not a draggable sheet): it stays still
 * while the content scrolls, leaves the reader visible above, and groups the
 * options into categories you swipe through horizontally.
 * [visible] drives the slide-up/slide-down open/close animation.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SettingsSheet(
    settings: AppSettings,
    visible: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val categories = listOf("Look", "Text", "Pages")
    val pagerState = rememberPagerState { categories.size }
    // one scroll state per category — switching tabs never resets your place
    val pageScroll = remember { List(categories.size) { ScrollState(0) } }
    // tall panel: most of the screen, the reader stays visible above
    val panelHeight = (LocalConfiguration.current.screenHeightDp * 0.68f).dp

    BackHandler(enabled = visible) { onDismiss() }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(260)),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(Modifier.fillMaxSize()) {
            // tap outside to close
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onDismiss() }
            )

            // A Surface (not a bare background) supplies LocalContentColor to every
            // Text inside — otherwise unstyled labels fall back to black on a dark panel.
            // MutableTransitionState(false) so the panel SLIDES in on first open
            // and slides back down on close.
            val panelState = remember { MutableTransitionState(false) }
            LaunchedEffect(visible) { panelState.targetState = visible }
            AnimatedVisibility(
                visibleState = panelState,
                enter = slideInVertically(tween(280)) { it } + fadeIn(tween(280)),
                exit = slideOutVertically(tween(240)) { it } + fadeOut(tween(240)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(panelHeight)
                        .navigationBarsPadding(),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    Column(Modifier.fillMaxSize()) {
                        TabRow(selectedTabIndex = pagerState.currentPage) {
                            categories.forEachIndexed { i, name ->
                                Tab(
                                    selected = pagerState.currentPage == i,
                                    onClick = { scope.launch { pagerState.animateScrollToPage(i) } },
                                    text = { Text(name, maxLines = 1) }
                                )
                            }
                        }

                        // swipe left/right to move between categories
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) { page ->
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(pageScroll[page])
                                    .padding(horizontal = 20.dp)
                                    .padding(top = 14.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                when (page) {
                                    0 -> LookSection(settings, context)
                                    1 -> TextSection(settings)
                                    else -> PagesSection(settings)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// --- category 1: theme, colors ---

@Composable
private fun LookSection(settings: AppSettings, context: Context) {
    Text(
        "Theme", style = MaterialTheme.typography.labelMedium
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val modes = ThemeMode.entries
        modes.forEachIndexed { i, mode ->
            SegmentedButton(
                selected = settings.themeMode == mode,
                onClick = { settings.themeMode = mode },
                shape = SegmentedButtonDefaults.itemShape(i, modes.size)
            ) {
                Text(
                    when (mode) {
                        ThemeMode.SYSTEM -> "System"
                        ThemeMode.LIGHT -> "Light"
                        ThemeMode.DARK -> "Dark"
                        ThemeMode.SEPIA -> "Sepia"
                    },
                    maxLines = 1
                )
            }
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Dynamic colors", style = MaterialTheme.typography.bodyMedium)
        Switch(
            checked = settings.dynamicColor,
            onCheckedChange = { settings.dynamicColor = it },
            enabled = settings.themeMode != ThemeMode.SEPIA
        )
    }

    Text("Color preset", style = MaterialTheme.typography.labelMedium)
    ChipRow {
        ColorPreset.entries.forEach { preset ->
            FilterChip(
                selected = settings.colorPreset == preset,
                enabled = settings.themeMode != ThemeMode.SEPIA,
                onClick = { settings.colorPreset = preset },
                label = {
                    Text(
                        when (preset) {
                            ColorPreset.DYNAMIC -> "Material You"
                            ColorPreset.INDIGO -> "Indigo"
                            ColorPreset.GREEN -> "Green"
                            ColorPreset.TEAL -> "Teal"
                            ColorPreset.ORANGE -> "Orange"
                            ColorPreset.ROSE -> "Rose"
                            ColorPreset.MONO -> "Mono"
                        },
                        maxLines = 1
                    )
                }
            )
        }
    }

    Text("Page colors", style = MaterialTheme.typography.labelMedium)
    ChipRow {
        PagePreset.entries.forEach { preset ->
            FilterChip(
                selected = settings.pagePreset == preset,
                onClick = { settings.pagePreset = preset },
                label = {
                    Text(
                        when (preset) {
                            PagePreset.AUTO -> "Auto"
                            PagePreset.WHITE -> "White"
                            PagePreset.SEPIA -> "Sepia"
                            PagePreset.GRAY -> "Gray"
                            PagePreset.DARK -> "Dark"
                        },
                        maxLines = 1
                    )
                }
            )
        }
    }
}

// --- category 2: font, size, spacing, alignment ---

@Composable
private fun TextSection(settings: AppSettings) {
    Text("Font", style = MaterialTheme.typography.labelMedium)
    ChipRow {
        FontPreset.entries.forEach { preset ->
            FilterChip(
                selected = settings.fontPreset == preset,
                onClick = { settings.fontPreset = preset },
                label = {
                    Text(
                        when (preset) {
                            FontPreset.DEFAULT -> "Sans"
                            FontPreset.SERIF -> "Serif"
                            FontPreset.LORA -> "Lora"
                            FontPreset.MONO -> "Mono"
                        },
                        maxLines = 1
                    )
                }
            )
        }
    }

    Text("Text color", style = MaterialTheme.typography.labelMedium)
    ChipRow {
        TextColor.entries.forEach { c ->
            FilterChip(
                selected = settings.textColor == c,
                onClick = { settings.textColor = c },
                label = {
                    Text(
                        when (c) {
                            TextColor.AUTO -> "Auto"
                            TextColor.BLACK -> "Black"
                            TextColor.DARK_GRAY -> "Dark gray"
                            TextColor.GRAY -> "Gray"
                            TextColor.WHITE -> "White"
                            TextColor.BROWN -> "Brown"
                        },
                        maxLines = 1
                    )
                }
            )
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Text size", style = MaterialTheme.typography.bodyMedium)
        Text(
            "${settings.textSize.roundToInt()} sp",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Slider(
        value = settings.textSize,
        onValueChange = { settings.textSize = it },
        valueRange = 12f..34f
    )

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Line spacing", style = MaterialTheme.typography.bodyMedium)
        Text(
            "%.2f".format(settings.lineSpacing),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Slider(
        value = settings.lineSpacing,
        onValueChange = { settings.lineSpacing = it },
        valueRange = 1.0f..2.5f
    )

    Text("Text alignment", style = MaterialTheme.typography.labelMedium)
    ChipRow {
        ParagraphAlign.entries.forEach { align ->
            FilterChip(
                selected = settings.paragraphAlign == align,
                onClick = { settings.paragraphAlign = align },
                label = {
                    Text(
                        when (align) {
                            ParagraphAlign.LEFT -> "Left"
                            ParagraphAlign.CENTER -> "Center"
                            ParagraphAlign.RIGHT -> "Right"
                            ParagraphAlign.JUSTIFY -> "Justify"
                        },
                        maxLines = 1
                    )
                }
            )
        }
    }
}

// --- category 3: layout, page turning ---

@Composable
private fun PagesSection(settings: AppSettings) {
    Text("Layout", style = MaterialTheme.typography.labelMedium)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val layouts = ReadingLayout.entries
        layouts.forEachIndexed { i, layout ->
            SegmentedButton(
                selected = settings.readingLayout == layout,
                onClick = { settings.readingLayout = layout },
                shape = SegmentedButtonDefaults.itemShape(i, layouts.size)
            ) {
                Text(
                    when (layout) {
                        ReadingLayout.VERTICAL -> "Scroll"
                        ReadingLayout.HORIZONTAL -> "Pages"
                    },
                    maxLines = 1
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Text("Interface", style = MaterialTheme.typography.labelMedium)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val modes = ChromeMode.entries
        modes.forEachIndexed { i, mode ->
            SegmentedButton(
                selected = settings.chromeMode == mode,
                onClick = { settings.chromeMode = mode },
                shape = SegmentedButtonDefaults.itemShape(i, modes.size)
            ) {
                Text(
                    when (mode) {
                        // text fills the screen; tap the middle to hide the bars
                        ChromeMode.OVERLAY -> "Fullscreen"
                        // bars keep their space; the text fits between them
                        ChromeMode.PINNED -> "Between bars"
                    },
                    maxLines = 1
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    // native word hyphenation at line ends (Hyphens.Auto / Paragraph) —
    // grouped with the page layout controls so the Text tab stays short
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Hyphenation", style = MaterialTheme.typography.bodyMedium)
        Switch(
            checked = settings.hyphenationEnabled,
            onCheckedChange = { settings.hyphenationEnabled = it }
        )
    }
    // page turning always slides — no animation option anymore
}

// --- speech settings live in the reader's voice player popup ---

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        content()
    }
}
