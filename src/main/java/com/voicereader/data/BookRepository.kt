package com.voicereader.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.voicereader.parse.BookParser
import com.voicereader.parse.ParsedBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class BookRepository(private val context: Context) {

    private val booksDir = File(context.filesDir, "books").apply { mkdirs() }
    private val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
    private val indexFile = File(context.filesDir, "index.json")
    private val lock = Any()

    private val _books = MutableStateFlow<List<BookMeta>>(emptyList())
    val books: StateFlow<List<BookMeta>> = _books

    @Volatile
    private var parseCache: Pair<String, ParsedBook>? = null

    init {
        refresh()
    }

    fun refresh() {
        synchronized(lock) {
            _books.value = loadFromDisk().sortedByDescending { it.addedAt }
        }
    }

    fun bookById(id: String): BookMeta? = _books.value.find { it.id == id }

    fun fileFor(meta: BookMeta): File = File(booksDir, meta.fileName)

    fun coverFor(meta: BookMeta): File? = meta.coverFileName?.let { File(coversDir, it) }

    suspend fun importBook(uri: Uri): Result<BookMeta> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = queryDisplayName(uri) ?: "book"
            importFile(uri, displayName)
        }
    }

    /**
     * Imports a book handed over by another app ("Open with" / ACTION_VIEW).
     * The URI may carry only a TEMPORARY FLAG_GRANT_READ_URI_PERMISSION
     * grant, so it is read directly — never takePersistableUriPermission
     * (providers reject persistable requests for shared reads). Files that
     * are already in the library are REUSED instead of copied: first by
     * source URI, then by the same name + byte-size match the folder scan
     * uses. Falls back to the URI's last segment when the provider does
     * not report a display name (file:// URIs).
     */
    suspend fun importSharedBook(uri: Uri): Result<BookMeta> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = queryDisplayName(uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: "book"
            // ONE snapshot of the library for both duplicate checks
            val existing = loadFromDisk()
            // same source document → already imported
            existing.find {
                !it.sourceUri.isNullOrEmpty() && it.sourceUri == uri.toString()
            }?.let { return@runCatching it }
            // same file name + byte size → the folder scan (or an earlier
            // share) already brought this exact file in
            val size = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
            }.getOrDefault(-1L)
            existing.find { isDuplicate(it, displayName, size, uri.toString()) }
                ?.let { return@runCatching it }
            importFile(uri, displayName)
        }
    }

    /**
     * Imports every supported book (TXT/EPUB/FB2/PDF) found under a folder
     * chosen with ACTION_OPEN_DOCUMENT_TREE. Files already in the library
     * are skipped (by normalized name + size, or source URI), so a re-scan
     * only parses and inserts genuinely new files. Returns how many were
     * added.
     */
    suspend fun importFromTree(tree: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val candidates = mutableListOf<FolderFile>()
            fun walk(docId: String) {
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
                runCatching {
                    context.contentResolver.query(
                        children,
                        arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE,
                            DocumentsContract.Document.COLUMN_SIZE
                        ),
                        null, null, null
                    )?.use { c ->
                        while (c.moveToNext()) {
                            val id = c.getString(0) ?: continue
                            val name = c.getString(1) ?: continue
                            val mime = c.getString(2) ?: ""
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                walk(id)
                            } else if (BookFormat.fromName(name) != null) {
                                val size = if (c.isNull(3)) -1L else c.getLong(3)
                                candidates += FolderFile(
                                    name,
                                    size,
                                    DocumentsContract.buildDocumentUriUsingTree(tree, id)
                                )
                            }
                        }
                    }
                }
            }
            walk(DocumentsContract.getTreeDocumentId(tree))

            // ONE snapshot of the library for the whole scan — reloading the
            // index per candidate used to be an O(n·m) disk read — and entries
            // added below are appended, so two identical copies sitting in the
            // same folder can't both slip through as "new"
            val seen = loadFromDisk().toMutableList()
            var added = 0
            for (file in candidates) {
                if (seen.any { isDuplicate(it, file.name, file.size, file.uri.toString()) }) continue
                runCatching { importFile(file.uri, file.name) }
                    .onSuccess { added++ }
                    .onSuccess { seen += it }
            }
            added
        }
    }

    /**
     * True when this folder file is already represented by [existing].
     * Matches on the normalized file name plus byte size (the stored copy
     * is a byte-identical stream copy of its source), or on the stored
     * source URI. Entries imported before source tracking existed fall
     * back to the size of their stored copy or a title≈file-name match.
     */
    private fun isDuplicate(existing: BookMeta, name: String, size: Long, uri: String): Boolean {
        if (existing.format != BookFormat.fromName(name)) return false
        // same source document → definitely the same book
        if (!existing.sourceUri.isNullOrEmpty() && existing.sourceUri == uri) return true
        // the imported copy has exactly the source's bytes, so its length
        // is the source size even for entries saved before source tracking
        val storedSize = existing.sourceSize.takeIf { it >= 0 }
            ?: fileFor(existing).length().takeIf { it > 0 }
            ?: -1L
        val sizeMatches = size > 0 && storedSize > 0 && storedSize == size
        val storedName = existing.sourceName
        return if (!storedName.isNullOrEmpty()) {
            val nameMatches = normalizeName(storedName) == normalizeName(name)
            // both sides identified → require both; if the provider (or the
            // old entry) didn't report a size, the name alone decides
            if (size > 0 && storedSize > 0) nameMatches && sizeMatches else nameMatches
        } else {
            // legacy entry: byte-identical stored copy, or a title that
            // mirrors the file name (the old, title-only comparison)
            sizeMatches ||
                normalizeName(existing.title) == normalizeName(name.substringBeforeLast('.'))
        }
    }

    /** Case/space-insensitive file-name form used for duplicate checks. */
    private fun normalizeName(name: String): String = name.trim().lowercase()

    /** One book file discovered while walking a picked folder. */
    private data class FolderFile(val name: String, val size: Long, val uri: Uri)

    private fun importFile(uri: Uri, displayName: String): BookMeta {
        val resolver = context.contentResolver
        val format = BookFormat.fromName(displayName)
            ?: throw IllegalArgumentException("Unsupported file: $displayName")

        val id = UUID.randomUUID().toString().take(8)
        val dest = File(booksDir, "$id.${format.extension}")
        val input = resolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open $displayName")
        input.use { ins ->
            dest.outputStream().use { out -> ins.copyTo(out) }
        }

        val parsed = try {
            BookParser.parse(dest, format)
        } catch (t: Throwable) {
            dest.delete()
            throw t
        }

        val coverName = parsed.cover?.let { saveCover(id, it) }
        val meta = BookMeta(
            id = id,
            format = format,
            title = parsed.title.ifBlank {
                displayName.substringBeforeLast('.')
            },
            author = parsed.author,
            addedAt = System.currentTimeMillis(),
            coverFileName = coverName,
            // remember where this copy came from — the stream copy above is
            // byte-identical, so dest.length() IS the source's byte size —
            // a later folder scan matches on it instead of duplicating us
            sourceName = displayName,
            sourceSize = dest.length(),
            sourceUri = uri.toString()
        )
        synchronized(lock) {
            val list = loadFromDisk().toMutableList()
            list.add(meta)
            persist(list)
        }
        refresh()
        return meta
    }

    suspend fun parseBook(meta: BookMeta): ParsedBook = withContext(Dispatchers.IO) {
        parseCache?.takeIf { it.first == meta.id }?.second?.let { return@withContext it }
        val file = fileFor(meta)
        if (!file.exists()) throw IllegalStateException("File missing: ${meta.fileName}")
        val parsed = BookParser.parse(file, meta.format)
        parseCache = meta.id to parsed
        parsed
    }

    fun savePosition(id: String, position: ReadingPosition) {
        synchronized(lock) {
            val list = loadFromDisk().toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) {
                list[idx] = list[idx].copy(position = position)
                persist(list)
                _books.value = list.sortedByDescending { it.addedAt }
            }
        }
    }

    /** Adds the bookmark if absent, removes it if present. Returns true if now bookmarked. */
    fun toggleBookmark(id: String, chapterIndex: Int, paragraphIndex: Int, charOffset: Int = -1): Boolean {        synchronized(lock) {
            val list = loadFromDisk().toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return false
            val existing = list[idx].bookmarks.any {
                it.chapterIndex == chapterIndex && it.paragraphIndex == paragraphIndex
            }
            val bookmarks = if (existing) {
                list[idx].bookmarks.filterNot {
                    it.chapterIndex == chapterIndex && it.paragraphIndex == paragraphIndex
                }
            } else {
                list[idx].bookmarks + Bookmark(
                    chapterIndex, paragraphIndex, System.currentTimeMillis(), charOffset
                )
            }
            list[idx] = list[idx].copy(bookmarks = bookmarks)
            persist(list)
            _books.value = list.sortedByDescending { it.addedAt }
            return !existing
        }
    }

    /** Toggles the favorite flag. Returns true if the book is now a favorite. */
    fun toggleFavorite(id: String): Boolean {
        synchronized(lock) {
            val list = loadFromDisk().toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return false
            val now = !list[idx].favorite
            list[idx] = list[idx].copy(favorite = now)
            persist(list)
            _books.value = list.sortedByDescending { it.addedAt }
            return now
        }
    }

    /** Moves a book into a folder (null = no folder). */
    fun setFolder(id: String, folder: String?) {
        synchronized(lock) {
            val list = loadFromDisk().toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return
            list[idx] = list[idx].copy(folder = folder?.trim()?.ifBlank { null })
            persist(list)
            _books.value = list.sortedByDescending { it.addedAt }
        }
    }

    /** All folder names in the library, sorted. */
    fun folders(): List<String> =
        _books.value.mapNotNull { it.folder }.distinct().sorted()

    fun deleteBook(meta: BookMeta) {
        synchronized(lock) {
            fileFor(meta).delete()
            meta.coverFileName?.let { File(coversDir, it).delete() }
            val list = loadFromDisk().filterNot { it.id == meta.id }
            persist(list)
            if (parseCache?.first == meta.id) parseCache = null
            _books.value = list.sortedByDescending { it.addedAt }
        }
    }

    // --- storage ---

    private fun loadFromDisk(): List<BookMeta> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val format = runCatching { BookFormat.valueOf(o.getString("format")) }
                        .getOrNull() ?: continue
                    add(
                        BookMeta(
                            id = o.getString("id"),
                            format = format,
                            title = o.optString("title", o.getString("id")),
                            author = if (o.isNull("author")) null else o.optString("author"),
                            addedAt = o.optLong("addedAt", 0L),
                            position = ReadingPosition(
                                chapterIndex = o.optInt("chapter", 0),
                                paragraphIndex = o.optInt("paragraph", 0),
                                percent = o.optInt("percent", 0),
                                charOffset = o.optInt("charOffset", -1)
                            ),
                            coverFileName = if (o.isNull("cover")) null else o.optString("cover"),
                            favorite = o.optBoolean("favorite", false),
                            folder = if (o.isNull("folder")) null else o.optString("folder"),
                            sourceName = if (o.isNull("sourceName")) null else o.optString("sourceName"),
                            sourceSize = o.optLong("sourceSize", -1L),
                            sourceUri = if (o.isNull("sourceUri")) null else o.optString("sourceUri"),
                            bookmarks = runCatching {
                                val bm = o.optJSONArray("bookmarks") ?: JSONArray()
                                buildList {
                                    for (j in 0 until bm.length()) {
                                        val b = bm.getJSONObject(j)
                                        add(
                                            Bookmark(
                                                chapterIndex = b.optInt("chapter", 0),
                                                paragraphIndex = b.optInt("paragraph", 0),
                                                addedAt = b.optLong("addedAt", 0L),
                                                charOffset = b.optInt("charOffset", -1)
                                            )
                                        )
                                    }
                                }
                            }.getOrDefault(emptyList())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Writes the index atomically: a temp file is written first and swapped in,
     * and the whole thing is exception-guarded — a failing disk write can never
     * crash the app (this runs after every page turn while reading).
     */
    private fun persist(list: List<BookMeta>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { m ->
                arr.put(
                    JSONObject().apply {
                        put("id", m.id)
                        put("format", m.format.name)
                        put("title", m.title)
                        if (m.author != null) put("author", m.author) else put("author", JSONObject.NULL)
                        put("addedAt", m.addedAt)
                        put("chapter", m.position.chapterIndex)
                        put("paragraph", m.position.paragraphIndex)
                        put("percent", m.position.percent)
                        put("charOffset", m.position.charOffset)
                        if (m.coverFileName != null) put("cover", m.coverFileName)
                        else put("cover", JSONObject.NULL)
                        put("favorite", m.favorite)
                        if (m.folder != null) put("folder", m.folder)
                        else put("folder", JSONObject.NULL)
                        if (m.sourceName != null) put("sourceName", m.sourceName)
                        else put("sourceName", JSONObject.NULL)
                        put("sourceSize", m.sourceSize)
                        if (m.sourceUri != null) put("sourceUri", m.sourceUri)
                        else put("sourceUri", JSONObject.NULL)
                        put(
                            "bookmarks",
                            JSONArray().apply {
                                m.bookmarks.forEach { b ->
                                    put(
                                        JSONObject().apply {
                                            put("chapter", b.chapterIndex)
                                            put("paragraph", b.paragraphIndex)
                                            put("addedAt", b.addedAt)
                                            put("charOffset", b.charOffset)
                                        }
                                    )
                                }
                            }
                        )
                    }
                )
            }
            val tmp = File(indexFile.parentFile, "index.json.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(indexFile)) {
                indexFile.delete()
                tmp.renameTo(indexFile)
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        }
    }.getOrNull()

    /** Decodes cover bytes, scales down and stores as jpg/png. Returns file name. */
    private fun saveCover(id: String, bytes: ByteArray): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (w / 2 >= 600 || h / 2 >= 900) {
            w /= 2
            h /= 2
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null

        val usePng = decoded.hasAlpha()
        val bmp = if (usePng) decoded else {
            // flatten alpha onto white for jpeg
            val flattened = Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888)
            Canvas(flattened).apply {
                drawColor(Color.WHITE)
                drawBitmap(decoded, 0f, 0f, null)
            }
            decoded.recycle()
            flattened
        }
        val name = "$id.${if (usePng) "png" else "jpg"}"
        File(coversDir, name).outputStream().use { s ->
            bmp.compress(
                if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                if (usePng) 100 else 85,
                s
            )
        }
        bmp.recycle()
        name
    }.getOrNull()
}
