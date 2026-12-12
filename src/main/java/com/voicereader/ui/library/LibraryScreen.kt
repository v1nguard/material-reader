package com.voicereader.ui.library

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voicereader.VoiceReaderApp
import com.voicereader.data.BookFormat
import com.voicereader.data.BookMeta
import com.voicereader.ui.SettingsSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    app: VoiceReaderApp,
    onOpenBook: (String) -> Unit
) {
    val books by app.repository.books.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var importing by remember { mutableStateOf(false) }
    // guards against a launch-time scan and a manual refresh overlapping
    var scanning by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<BookMeta?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var newFolderFor by remember { mutableStateOf<BookMeta?>(null) }
    var newFolderName by remember { mutableStateOf("") }

    val folders = remember(books) {
        books.mapNotNull { it.folder }.distinct().sorted()
    }
    var filter by remember { mutableStateOf("All") }
    val filterOptions = remember(folders) { listOf("All", "Favorites") + folders }
    LaunchedEffect(filterOptions) {
        if (filter !in filterOptions) filter = "All"
    }
    val visibleBooks = remember(books, filter) {
        when (filter) {
            "All" -> books
            "Favorites" -> books.filter { it.favorite }
            else -> books.filter { it.folder == filter }
        }
    }

    /**
     * Re-scans a picked/saved books folder: existing entries are skipped
     * inside the repository (name + size / source URI), so this only parses
     * genuinely new files. [silent] runs without the blocking overlay or a
     * "nothing new" snackbar — used for the automatic check on launch.
     */
    fun rescanFolder(uri: Uri, silent: Boolean) {
        if (scanning) {
            // never run two scans at once — their dedupe snapshots would
            // race and could both import the same new file
            if (!silent) message = "A library refresh is already running"
            return
        }
        scanning = true
        if (!silent) importing = true
        scope.launch {
            val result = app.repository.importFromTree(uri)
            scanning = false
            importing = false
            message = result.fold(
                onSuccess = { n ->
                    when {
                        n > 0 -> "Added $n book${if (n == 1) "" else "s"}"
                        silent -> null
                        else -> "No new books found in that folder"
                    }
                },
                // a silent launch scan fails quietly (e.g. revoked grant);
                // the Refresh button surfaces the same error explicitly
                onFailure = { if (silent) null else it.message ?: "Folder import failed" }
            )
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            // persist the grant (not just a temporary one) and remember the
            // folder, so later launches can re-scan it without re-picking
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            app.settings.booksFolderUri = uri.toString()
            rescanFolder(uri, silent = false)
        }
    }

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(m)
        message = null
    }

    // automatic check on launch: quietly import anything newly added to the
    // saved books folder — no overlay, no snackbar unless books appeared
    LaunchedEffect(Unit) {
        val saved = app.settings.booksFolderUri ?: return@LaunchedEffect
        rescanFolder(Uri.parse(saved), silent = true)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Material Reader") },
                actions = {
                    // subtle re-scan of the saved books folder: picks up files
                    // added since the last import (existing books are skipped,
                    // so their progress and bookmarks stay intact)
                    if (app.settings.booksFolderUri != null) {
                        IconButton(
                            onClick = {
                                app.settings.booksFolderUri?.let { saved ->
                                    rescanFolder(Uri.parse(saved), silent = false)
                                }
                            },
                            enabled = !importing && !scanning
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh library")
                        }
                    }
                    IconButton(onClick = {
                        folderPicker.launch(null)
                    }) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = "Import folder")
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            if (books.isEmpty()) {
                EmptyState(Modifier.fillMaxSize())
            } else {
                Column(Modifier.fillMaxSize()) {
                    // All / Favorites / folder filter chips
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        filterOptions.forEach { option ->
                            FilterChip(
                                selected = filter == option,
                                onClick = { filter = option },
                                label = { Text(option) }
                            )
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(visibleBooks, key = { it.id }) { book ->
                            BookCard(
                                app = app,
                                book = book,
                                onClick = { onOpenBook(book.id) },
                                onDelete = { deleteTarget = book },
                                onToggleFavorite = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            app.repository.toggleFavorite(book.id)
                                        }
                                    }
                                },
                                onAssignFolder = { folder ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            app.repository.setFolder(book.id, folder)
                                        }
                                    }
                                },
                                folders = folders,
                                onCreateFolder = {
                                    newFolderName = ""
                                    newFolderFor = book
                                }
                            )
                        }
                    }
                }
            }

            if (importing) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Importing\u2026",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete book?") },
            text = { Text("\u201C${target.title}\u201D will be removed from the library.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { app.repository.deleteBook(target) }
                    }
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }

    newFolderFor?.let { target ->
        AlertDialog(
            onDismissRequest = { newFolderFor = null },
            title = { Text("New folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    singleLine = true,
                    placeholder = { Text("e.g. Sci-Fi") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newFolderName.isNotBlank(),
                    onClick = {
                        val name = newFolderName.trim()
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                app.repository.setFolder(target.id, name)
                            }
                        }
                        newFolderFor = null
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { newFolderFor = null }) { Text("Cancel") }
            }
        )
    }

    SettingsSheet(
        settings = app.settings,
        visible = showSettings,
        onDismiss = { showSettings = false }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun BookCard(
    app: VoiceReaderApp,
    book: BookMeta,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAssignFolder: (String?) -> Unit,
    folders: List<String>,
    onCreateFolder: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var folderMenuOpen by remember { mutableStateOf(false) }

    // the options menu is opened by holding the card — no buttons on the card
    Box {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            // tap opens the book; hold (long-press) opens its options menu
            .combinedClickable(
                onClick = onClick,
                onLongClick = { menuOpen = true }
            ),
        colors = CardDefaults.cardColors(
            // On light/sepia pages the Low tint is nearly invisible against
            // the background — bump to Highest so tiles stand out the way
            // they already do on dark (which keeps Low, unchanged).
            containerColor = MaterialTheme.colorScheme.let { s ->
                if (s.background.luminance() > 0.5f) s.surfaceContainerHighest
                else s.surfaceContainerLow
            }
        )
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverImage(app, book, Modifier.width(76.dp).height(106.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        book.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = true)
                    )
                    if (book.folder != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            book.folder,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    book.author ?: book.format.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.position.percent > 0) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(
                            progress = { book.position.percent / 100f },
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${book.position.percent}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            androidx.compose.material3.DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false }
                ) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(if (book.favorite) "Remove favorite" else "Add to favorites") },
                        leadingIcon = {
                            Icon(
                                if (book.favorite) Icons.Filled.FavoriteBorder else Icons.Filled.Favorite,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onToggleFavorite()
                        }
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Move to folder") },
                        leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            folderMenuOpen = true
                        }
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Delete") },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
                androidx.compose.material3.DropdownMenu(
                    expanded = folderMenuOpen,
                    onDismissRequest = { folderMenuOpen = false }
                ) {
                    if (book.folder != null) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("No folder") },
                            onClick = {
                                folderMenuOpen = false
                                onAssignFolder(null)
                            }
                        )
                    }
                    folders.forEach { f ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(f)
                                    if (f == book.folder) {
                                        Spacer(Modifier.width(8.dp))
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = "Current folder",
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            },
                            onClick = {
                                folderMenuOpen = false
                                if (f != book.folder) onAssignFolder(f)
                            }
                        )
                    }
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("New folder…") },
                        onClick = {
                            folderMenuOpen = false
                            onCreateFolder()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverImage(app: VoiceReaderApp, book: BookMeta, modifier: Modifier) {
    var bitmap by remember(book.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(book.id) {
        val file = app.repository.coverFor(book)
        if (file != null && file.exists()) {
            bitmap = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(file.absolutePath)
            }
        }
    }
    val bm = bitmap
    if (bm != null) {
        Image(
            bitmap = bm.asImageBitmap(),
            contentDescription = null,
            modifier = modifier.clip(RoundedCornerShape(4.dp)),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                formatIcon(book.format),
                contentDescription = book.format.label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

private fun formatIcon(format: BookFormat) = when (format) {
    BookFormat.TXT -> Icons.Filled.Description
    BookFormat.EPUB -> Icons.Filled.MenuBook
    BookFormat.FB2 -> Icons.Filled.Article
    BookFormat.PDF -> Icons.Filled.PictureAsPdf
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.MenuBook,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "No books yet",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Tap the folder icon at the top to add books",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
