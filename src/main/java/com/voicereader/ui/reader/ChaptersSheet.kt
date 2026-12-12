package com.voicereader.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voicereader.parse.ParsedBook

/**
 * Books like Neuromancer have numbered chapters but no names, so the raw
 * extracted heading ("1", "2") reads as broken in the list — show those
 * as "Chapter N" instead. Real names pass through untouched.
 */
internal fun chapterDisplayName(title: String, index: Int): String {
    val t = title.trim()
    if (t.isEmpty()) return "Chapter ${index + 1}"
    if (t.length <= 4 && t.all { it.isDigit() || it == '.' || it == ' ' }) {
        val n = t.filter { it.isDigit() }.toIntOrNull()
        return if (n != null && n > 0) "Chapter $n" else "Chapter ${index + 1}"
    }
    return t
}

/**
 * Chapter picker — chapters only (bookmarks live in their own sheet,
 * opened by long-pressing the bookmark icon).
 * Selected chapter uses primaryContainer background with onPrimaryContainer
 * text so it stays readable on light and dark themes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChaptersSheet(
    parsed: ParsedBook,
    current: Int,
    currentPageCount: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Chapters",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        LazyColumn(
            Modifier
                .heightIn(max = 520.dp)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            itemsIndexed(parsed.chapters) { i, ch ->
                val selected = i == current
                // explicit colors: readable regardless of theme
                val container = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                }
                val headline = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                val supporting = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                // real page count for the chapter being read — the exact
                // number the page bar shows (counting every chapter means
                // measuring the whole book, which stalled opening)
                ListItem(
                    headlineContent = {
                        Text(
                            chapterDisplayName(ch.title, i),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = headline,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    supportingContent = if (selected && currentPageCount > 0) {
                        {
                            Text(
                                "$currentPageCount pages",
                                style = MaterialTheme.typography.labelSmall,
                                color = supporting
                            )
                        }
                    } else null,
                    colors = ListItemDefaults.colors(containerColor = container),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(i) }
                        .padding(horizontal = 4.dp)
                )
            }
        }
    }
}
