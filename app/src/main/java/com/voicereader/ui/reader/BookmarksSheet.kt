package com.voicereader.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voicereader.data.Bookmark
import com.voicereader.parse.ParsedBook

/**
 * The dedicated bookmark list — opened by long-pressing the bookmark icon
 * in the reader's top bar. No dividers: a stray section line read as a
 * "white line" at the bottom of the old combined menu.
 */

/**
 * Exact char offset a bookmark points at: fresh bookmarks store the start
 * of the page they were taken on; legacy ones (predating char offsets)
 * convert their (chapter, paragraph) through the paragraph table — the page
 * containing that paragraph is also where such a bookmark jumps, so the
 * displayed number always matches the jump destination.
 */
private fun bookmarkChar(parsed: ParsedBook, b: Bookmark): Int =
    if (b.charOffset >= 0) {
        b.charOffset
    } else {
        parsed.paragraphCharOffsets.getOrNull(
            (parsed.chapterOffsets.getOrNull(b.chapterIndex) ?: 0) + b.paragraphIndex
        ) ?: 0
    }
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookmarksSheet(
    parsed: ParsedBook,
    bookmarks: List<Bookmark>,
    // live lookup: exact char offset -> the 1-based number of the CURRENT
    // measured page holding it, so the list always shows the very page a
    // tap will jump to (never a stale paragraph-based number)
    pageNumberOf: (Int) -> Int,
    onSelect: (Bookmark) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Bookmarks",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        LazyColumn(
            Modifier
                .heightIn(max = 520.dp)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            if (bookmarks.isEmpty()) {
                item {
                    Text(
                        "No bookmarks yet — tap the bookmark icon while reading",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
                    )
                }
            } else {
                itemsIndexed(
                    bookmarks,
                    key = { _, b -> "${b.chapterIndex}:${b.paragraphIndex}" }
                ) { _, b ->
                    val chTitle = parsed.chapters.getOrNull(b.chapterIndex)?.title ?: ""
                    ListItem(
                        headlineContent = {
                            Text(
                                chapterDisplayName(chTitle, b.chapterIndex),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        supportingContent = {
                            Text(
                                "Page ${pageNumberOf(bookmarkChar(parsed, b))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        leadingContent = {
                            Icon(
                                Icons.Filled.Bookmark,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(b) }
                            .padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}
