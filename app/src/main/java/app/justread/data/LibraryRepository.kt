package app.justread.data

import android.content.Context
import android.content.res.AssetManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.AtomicFile
import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.domain.ReaderMark
import app.justread.domain.ReaderSettings
import app.justread.domain.ShelfGroup
import app.justread.domain.RssSource
import app.justread.domain.SourceCheckPlan
import app.justread.domain.SourceCheckRecord
import app.justread.domain.StylePreset
import app.justread.domain.SubscriptionDef
import app.justread.domain.TextRule
import app.justread.rss.RssFeedParser
import app.justread.rss.RssPage
import app.justread.source.HealthVerdict
import app.justread.source.RuleEngine
import app.justread.source.SourceHealth
import app.justread.reader.textLength
import app.justread.reader.localFraction
import app.justread.text.TextRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import app.justread.importing.ImportedBook
import app.justread.source.SearchHit
import app.justread.source.SourceHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

data class LibrarySnapshot(
    val loaded: Boolean = false,
    val failure: String? = null,
    val file: LibraryFile = LibraryFile(),
    val catalog: List<Book> = emptyList(),
    val catalogVariants: Map<String, List<Book>> = emptyMap(),
)

data class SearchProgress(val done: Int, val total: Int, val failures: Int, val added: List<SearchHit>, val error: String? = null)

class LibraryRepository(
    context: Context,
    private val http: SourceHttp = SourceHttp(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val root = File(context.filesDir, "library").apply { mkdirs() }
    private val assets: AssetManager = context.assets
    private val connectivity: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val catalogBodies = linkedMapOf<String, Map<String, List<String>>>()
    private val queries = SourceQueries(http)
    private val store = LibraryStore(root)
    private val chapterLoads = Array(64) { Mutex() }
    private val _state = MutableStateFlow(LibrarySnapshot())
    val state: StateFlow<LibrarySnapshot> = _state.asStateFlow()
    private var sequence = 0

    fun markLoadFailed(reason: String?) {
        _state.value = _state.value.copy(loaded = false, failure = reason)
    }

    suspend fun load() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_state.value.loaded) return@withLock
            val stored = try {
                store.read()?.let { it.copy(settings = it.settings.clamped()) }
            } catch (_: Exception) {
                error("无法打开本地书库，原有数据已保留。请检查存储空间后重试。")
            }
            val legacy = loadCatalog()
            val archive = ArchiveCatalog.decode(assets.open("books/archive.json").bufferedReader().use { it.readText() })
            val archiveIds = archive.books.map { it.book.id }.toSet()
            archive.books.forEach { catalogBodies[it.book.id] = it.paragraphs }
            archive.alternatives.values.flatten().forEach { catalogBodies[it.book.id] = it.paragraphs }
            val catalog = archive.books.map { it.book } + legacy.filterNot { it.id in archiveIds }
            val variants = archive.alternatives.mapValues { it.value.map(ImportedBook::book) }
            val file = if (stored == null) {
                val fresh = archive.books.asReversed().fold(LibraryFile(welcomeDone = true)) { library, book ->
                    insert(library, book.book, book.paragraphs)
                }
                store.write(fresh)
                fresh
            } else stored.copy(books = stored.books.map { saved ->
                // Upgrade the complete bundled local sample without disturbing an existing anchor.
                val original = catalog.firstOrNull { it.id == saved.id && it.localChapterLengths.isNotEmpty() }
                if (original == null || saved.archiveKey != original.archiveKey || saved.chapters != original.chapters) saved
                else {
                    val text = catalogBodies.getValue(saved.id).getValue(saved.chapters[saved.chapterIndex.coerceIn(saved.chapters.indices)].id)
                    saved.copy(localChapterLengths = original.localChapterLengths,
                        chapterFraction = text.localFraction(saved.paragraphIndex, saved.characterOffset))
                }
            })
            _state.value = LibrarySnapshot(loaded = true, file = file, catalog = catalog, catalogVariants = variants)
        }
    }

    suspend fun chooseWelcome(withSamples: Boolean) = edit { file ->
        if (file.welcomeDone) return@edit file
        val samples = if (withSamples) _state.value.catalog.take(3) else emptyList()
        var next = file.copy(welcomeDone = true)
        samples.forEach { book -> next = insert(next, book, catalogBodies[book.id].orEmpty()) }
        next
    }

    suspend fun addCatalogBook(id: String): Book = editValue { file ->
        val saved = file.books.find { it.id == id }
        if (saved != null) {
            val restored = saved.copy(inShelf = true)
            return@editValue file.copy(books = file.books.map { if (it.id == id) restored else it }) to restored
        }
        val book = _state.value.catalog.find { it.id == id } ?: error("找不到这本公版书。")
        val inserted = insert(file, book.copy(inShelf = true), catalogBodies[id].orEmpty())
        inserted to inserted.books.first { it.id == id }
    }

    suspend fun addImported(books: List<ImportedBook>): Int = editValue { file ->
        var next = file
        var added = 0
        books.forEach { imported ->
            val existing = next.books.find {
                it.archiveKey == null && !it.remote && it.title == imported.book.title && it.author == imported.book.author
            }
            if (existing == null) {
                next = insert(next, imported.book, imported.paragraphs)
                added++
            } else if (!existing.inShelf) {
                next = next.copy(books = next.books.map { if (it.id == existing.id) it.copy(inShelf = true) else it })
                added++
            }
        }
        next to added
    }

    suspend fun removeBook(id: String) = removeBooks(listOf(id))

    suspend fun removeBooks(ids: List<String>) = setShelfMembership(ids, false)

    suspend fun restoreShelf(ids: List<String>) = setShelfMembership(ids, true)

    private suspend fun setShelfMembership(ids: List<String>, included: Boolean) = edit { file ->
        val selected = ids.toHashSet()
        file.copy(books = file.books.map { if (it.id in selected) it.copy(inShelf = included) else it })
    }

    suspend fun setPinned(ids: List<String>, pinned: Boolean) = edit { file ->
        val selected = ids.toHashSet()
        file.copy(books = file.books.map { if (it.id in selected) it.copy(pinned = pinned) else it })
    }

    suspend fun finishBooks(ids: Set<String>) = edit { file ->
        file.copy(books = file.books.map { if (it.id in ids) it.copy(finished = true) else it })
    }

    suspend fun setFinished(id: String, finished: Boolean) = edit { file ->
        file.copy(books = file.books.map { if (it.id == id) it.copy(finished = finished) else it })
    }

    suspend fun savePosition(id: String, chapterIndex: Int, paragraphIndex: Int, characterOffset: Int, expectedChapter: String) = edit { file ->
        file.copy(books = file.books.map { book ->
            val chapter = book.chapters.getOrNull(chapterIndex)
            if (book.id != id || chapter?.id != expectedChapter) book else {
                val body = readParagraphs(id, chapter.id)
                val paragraph = paragraphIndex.coerceIn(0, body.lastIndex.coerceAtLeast(0))
                val character = safeOffset(body.getOrNull(paragraph).orEmpty(), characterOffset)
                val fraction = if (book.localChapterLengths.isNotEmpty()) body.localFraction(paragraph, character)
                    else paragraphFraction(body, paragraph, character)
                book.copy(chapterIndex = chapterIndex, paragraphIndex = paragraph, characterOffset = character,
                    chapterFraction = fraction, lastOpenedAt = clock())
            }
        })
    }

    suspend fun paragraphs(bookId: String, chapterId: String): List<String> = withContext(Dispatchers.IO) {
        readParagraphs(bookId, chapterId)
    }

    private fun readParagraphs(bookId: String, chapterId: String): List<String> = try {
        AtomicFile(chapterFile(bookId, chapterId)).openRead().bufferedReader().use { it.readText() }
            .split('\u001e').filter(String::isNotEmpty)
    } catch (_: FileNotFoundException) { emptyList() }

    suspend fun ensureChapter(bookId: String, index: Int, userInitiated: Boolean): List<String> =
        loadChapter(bookId, index, userInitiated, refresh = false)

    suspend fun refreshChapter(bookId: String, index: Int): List<String> =
        loadChapter(bookId, index, userInitiated = true, refresh = true)

    private suspend fun loadChapter(bookId: String, index: Int, userInitiated: Boolean, refresh: Boolean): List<String> =
        withContext(Dispatchers.IO) {
            val lock = chapterLoads[(bookId.hashCode() * 31 + index).mod(chapterLoads.size)]
            lock.withLock {
                val file = _state.value.file
                val book = file.books.find { it.id == bookId } ?: error("找不到这本书。")
                val chapter = book.chapters.getOrNull(index) ?: error("没有这一章。")
                if (chapter.volume && chapter.url == null) return@withLock listOf(chapter.title)
                val cached = if (chapter.cached) readParagraphs(bookId, chapter.id) else emptyList()
                if (cached.isNotEmpty() && (!refresh || book.sourceId == null)) return@withLock cached
                if (!userInitiated && file.settings.wifiOnlyDownloads && !unmetered()) return@withLock emptyList()
                if (book.sourceId == null) error("这一章只收录了目录，本机没有正文。")
                val source = file.sources.find { it.url == book.sourceId && it.enabled }
                    ?: error("当前书源已停用或移除，可以换源或继续读已缓存正文。")
                val body = queries.content(source, chapter, book.chapters.getOrNull(index + 1)?.url)
                edit { latest ->
                    val current = latest.books.find { it.id == bookId }
                    val currentChapter = current?.chapters?.getOrNull(index)
                    if (current?.sourceId != book.sourceId || currentChapter?.id != chapter.id || currentChapter.url != chapter.url) {
                        error("目录已经变化，本次加载已取消。")
                    }
                    writeParagraphs(bookId, chapter.id, body)
                    latest.copy(books = latest.books.map { saved ->
                        if (saved.id != bookId) saved else saved.copy(chapters = saved.chapters.mapIndexed { at, meta ->
                            if (at == index) meta.copy(cached = true, paragraphCount = body.size) else meta
                        })
                    })
                }
                body
            }
        }

    suspend fun addNote(bookId: String, chapterIndex: Int, paragraphIndex: Int, quote: String, body: String,
                        characterOffset: Int = 0, draftKey: String? = null) =
        edit { file ->
            val book = file.books.find { it.id == bookId } ?: error("找不到这本书。")
            val chapter = book.chapters.getOrNull(chapterIndex) ?: error("找不到这一章。")
            val raw = readParagraphs(bookId, chapter.id).getOrNull(paragraphIndex) ?: error("找不到这段原文。")
            val offset = safeOffset(raw, characterOffset)
            if (body.isBlank() && file.notes.any { it.bookId == bookId && it.isBookmark &&
                    (it.chapterId == chapter.id || it.chapterId == null && it.chapterIndex == chapterIndex) &&
                    it.paragraphIndex == paragraphIndex && it.characterOffset == offset }) return@edit file
            val note = Note(id = nextId("note"), bookId = bookId, chapterIndex = chapterIndex, paragraphIndex = paragraphIndex,
                quote = quote.ifBlank { raw }.take(240), body = body.take(2000), createdAt = clock(), characterOffset = offset,
                chapterId = chapter.id, sourceId = book.sourceId, paragraphFingerprint = ReaderMark.fingerprint(raw))
            file.commitNote(note, draftKey)
        }

    suspend fun deleteNote(id: String) = edit { file -> file.copy(notes = file.notes.filterNot { it.id == id }) }

    suspend fun restoreNotes(items: List<Note>) = edit { file ->
        val valid = file.books.mapTo(hashSetOf()) { it.id }
        file.copy(notes = (file.notes + items.filter { it.bookId in valid }).distinctBy { it.id }.sortedByDescending { it.createdAt })
    }

    suspend fun deleteHistory(ids: Set<String>) = edit { file ->
        file.copy(activities = file.activities.filterNot { it.id in ids })
    }

    suspend fun updateNote(id: String, body: String) = edit { file ->
        if (body.isBlank()) error("请先写下想法。")
        val note = file.notes.firstOrNull { it.id == id } ?: error("这条摘记已被移除。")
        file.commitNote(note.copy(body = body.trim().take(2000)))
    }

    suspend fun saveNoteDraft(key: String, body: String) = edit { file ->
        if (key.length !in 1..240) return@edit file
        val drafts = file.noteDrafts - key
        file.copy(noteDrafts = if (body.isBlank()) drafts else (drafts + (key to body.take(2000))).entries.toList().takeLast(64).associate { it.toPair() })
    }

    suspend fun updateSettings(settings: ReaderSettings) = edit { file ->
        file.copy(settings = settings.clamped())
    }

    suspend fun setShelfGrid(grid: Boolean) = edit { it.copy(shelfGrid = grid) }

    suspend fun setAppearance(mode: String) = edit { file ->
        if (mode !in setOf("light", "white", "dark", "system")) return@edit file
        val paper = when {
            mode == "white" && file.lastDayAppearance != "white" && file.settings.theme == "paper" -> "white"
            mode == "light" && file.lastDayAppearance == "white" && file.settings.theme == "white" -> "paper"
            else -> file.settings.theme
        }
        file.copy(appearance = mode, settings = file.settings.copy(theme = paper),
            lastDayAppearance = if (mode == "white" || mode == "light") mode else file.lastDayAppearance)
    }

    suspend fun setShelfFilter(filter: String) = edit { file ->
        file.copy(shelfFilter = filter.takeIf { it in setOf("all", "reading", "unread", "finished") } ?: "all")
    }

    suspend fun setShelfSort(sort: String) = edit { file ->
        file.copy(shelfSort = sort.takeIf { it in setOf("recent", "added", "title", "author") } ?: "recent")
    }

    suspend fun rememberSearch(keyword: String) = edit { file ->
        val word = keyword.trim().take(160)
        if (word.isEmpty()) file else file.copy(searchHistory = (listOf(word) + file.searchHistory.filterNot { it == word }).take(12))
    }

    suspend fun clearSearchHistory() = edit { it.copy(searchHistory = emptyList()) }

    suspend fun savePreset(name: String) = edit { file ->
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty() || clean.length > 24) error("预设名称需要 1 到 24 个字。")
        if (file.presets.any { it.name.equals(clean, ignoreCase = true) }) error("已经有同名预设。")
        if (file.presets.size >= 10) error("最多保存 10 个预设。")
        file.copy(
            presets = file.presets + StylePreset(nextId("preset"), clean, file.settings.clamped()),
        )
    }

    suspend fun deletePreset(id: String) = edit { file ->
        file.copy(presets = file.presets.filterNot { it.id == id })
    }

    suspend fun applyPreset(id: String) = edit { file ->
        val preset = file.presets.find { it.id == id } ?: return@edit file
        file.copy(settings = preset.settings.clamped())
    }

    internal suspend fun moveBooks(ids: Set<String>, target: String?) = edit { it.moveBooks(ids, target) }
    internal suspend fun shiftGroup(id: String, step: Int) = edit { it.shiftGroup(id, step) }

    suspend fun createGroup(name: String) = edit { file ->
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty() || clean.length > 24) error("分组名称需要 1 到 24 个字。")
        if (file.groups.size >= 32) error("最多 32 个分组。")
        file.copy(groups = file.groups + ShelfGroup(nextId("group"), clean, clock()))
    }

    suspend fun renameGroup(id: String, name: String) = edit { file ->
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty() || clean.length > 24) error("分组名称需要 1 到 24 个字。")
        file.copy(groups = file.groups.map { if (it.id == id) it.copy(name = clean) else it })
    }

    suspend fun deleteGroup(id: String) = edit { file ->
        file.copy(
            groups = file.groups.filterNot { it.id == id },
            books = file.books.map { it.copy(groupIds = it.groupIds.filterNot { group -> group == id }) },
        )
    }

    suspend fun toggleGroup(bookId: String, groupId: String) = edit { file ->
        file.copy(
            books = file.books.map { book ->
                if (book.id != bookId) book
                else {
                    val ids = if (groupId in book.groupIds) book.groupIds - groupId else book.groupIds + groupId
                    book.copy(groupIds = ids)
                }
            },
        )
    }

    suspend fun replaceSources(sources: List<BookSource>) = edit { file ->
        val byUrl = file.sources.associateByTo(linkedMapOf()) { it.url }
        for (source in sources) {
            val prior = byUrl[source.url]
            if (prior == null) byUrl[source.url] = source
            else if (prior.rawJson != source.rawJson && revision(source.rawJson) >= revision(prior.rawJson)) byUrl[source.url] = source.copy(
                enabled = prior.enabled, enabledExplore = prior.enabledExplore, customOrder = prior.customOrder,
                respondTimeMs = prior.respondTimeMs,
            )
        }
        file.copy(sources = byUrl.values.sortedBy { it.customOrder })
    }

    private fun revision(rawJson: String): Long = RuleEngine.field(RuleEngine.rootObject(rawJson), "lastUpdateTime").toLongOrNull() ?: 0L

    suspend fun undoSourceChange(before: List<BookSource>, deleted: Boolean): Int = editValue { file ->
        val requested = before.associateBy { it.url }
        val current = file.sources.associateByTo(linkedMapOf()) { it.url }
        var restored = 0
        for ((url, saved) in requested) {
            val existing = current[url]
            if (deleted && existing == null) {
                current[url] = saved
                restored++
            } else if (!deleted && existing != null && existing.enabled != saved.enabled) {
                current[url] = existing.copy(enabled = saved.enabled)
                restored++
            }
        }
        file.copy(sources = current.values.sortedBy { it.customOrder }) to restored
    }

    suspend fun deleteSource(url: String) = deleteSources(setOf(url))

    suspend fun deleteSources(urls: Set<String>) = edit { file -> file.copy(sources = file.sources.filterNot { it.url in urls }) }

    suspend fun setSourceEnabled(url: String, enabled: Boolean) = setSourcesEnabled(setOf(url), enabled)

    suspend fun setSourcesEnabled(urls: Set<String>, enabled: Boolean) = edit { file ->
        file.copy(sources = file.sources.map { if (it.url in urls) it.copy(enabled = enabled) else it })
    }

    suspend fun search(
        keyword: String, page: Int = 1, scope: Set<String>? = null,
        onProgress: suspend (SearchProgress) -> Unit,
    ): Unit = coroutineScope {
        val query = keyword.trim()
        val sources = _state.value.file.sources.filter { it.enabled && it.searchUrl.isNotBlank() && (scope == null || it.url in scope) }
        if (query.isEmpty() || sources.isEmpty()) return@coroutineScope
        val responses = Channel<Result<List<SearchHit>>>(8)
        val queue = java.util.concurrent.atomic.AtomicInteger()
        var failures = 0
        onProgress(SearchProgress(0, sources.size, 0, emptyList()))
        // Six fixed workers regardless of whether the user has ten or a thousand sources.
        repeat(minOf(sources.size, 6)) {
            launch {
                while (true) {
                    val source = sources.getOrNull(queue.getAndIncrement()) ?: break
                    val result = try { Result.success(queries.search(source, query, page)) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { Result.failure(failure) }
                    responses.send(result)
                }
            }
        }

        repeat(sources.size) { index ->
            val result = responses.receive()
            val found = result.getOrDefault(emptyList())
            if (result.isFailure) failures++
            onProgress(SearchProgress(index + 1, sources.size, failures, found, result.exceptionOrNull()?.message))
        }
    }

    suspend fun preview(hit: SearchHit): Book {
        val file = _state.value.file
        val source = file.sources.firstOrNull { it.url == hit.sourceUrl && it.enabled } ?: error("当前书源未启用。")
        return file.books.find { it.sourceId == source.url && it.url == hit.bookUrl } ?: queries.catalog(source, hit, clock())
    }

    suspend fun addPreview(candidate: Book): Book = editValue { file ->
        val ready = file.bookForAddition(candidate) { nextId("net") }
        insert(file, ready, emptyMap()) to ready
    }

    suspend fun refreshCover(book: Book) {
        val source = _state.value.file.sources.firstOrNull { it.url == book.sourceId && it.enabled } ?: error("当前书源未启用。")
        val (url, bytes) = queries.refreshCover(source, book)
        edit { file ->
            val current = file.books.firstOrNull { it.id == book.id && it.sourceId == source.url && it.url == book.url }
            check(current != null && source in file.sources) { "书源已变化，请重新刷新。" }
            val updated = current.copy(coverUrl = url, coverRevision = clock())
            val target = checkNotNull(coverFile(root, updated))
            target.baseFile.parentFile?.mkdirs()
            writeAtomic(target, bytes)
            file.copy(books = file.books.map { if (it.id == current.id) updated else it })
        }
    }

    suspend fun record(book: Book, chapterIndex: Int, type: String) = edit { file ->
        val chapter = book.chapters.getOrNull(chapterIndex) ?: return@edit file
        val now = clock()
        val recent = file.activities.any {
            it.bookId == book.id && it.chapterId == chapter.id && it.type == type && now - it.at < 30_000
        }
        if (recent) return@edit file
        val entry = ActivityEntry(
            id = nextId("act"),
            bookId = book.id,
            sourceId = book.sourceId,
            chapterIndex = chapterIndex,
            chapterId = chapter.id,
            type = type,
            at = now,
        )
        file.copy(activities = (listOf(entry) + file.activities).take(200))
    }

    fun exportBackup(password: CharArray?): ByteArray =
        BackupCodec.encode(_state.value.file.localBackup(::readParagraphs), password)

    suspend fun restore(payload: BackupPayload, includeSettings: Boolean): Int = editValue { file ->
        payload.validate()
        var next = file
        var added = 0
        val valid = mutableSetOf<String>()
        val groups = file.groups.toMutableList()
        val mapped = payload.groups.associate { group ->
            val same = groups.find { it.name == group.name }
            val target = same ?: if (groups.size < 32) group.copy(id = nextId("group")).also { groups.add(it) } else null
            group.id to target?.id
        }
        next = next.copy(groups = groups)
        for (book in payload.books) {
            val prior = next.books.find { it.id == book.id }
            if (prior != null && (prior.remote || prior.title != book.title || prior.author != book.author)) continue
            if (prior == null && next.books.any { it.title == book.title && it.author == book.author && it.archiveKey == book.archiveKey }) continue
            val bodies = payload.chapters[book.id].orEmpty().filterValues { it.isNotEmpty() }
            val groupIds = book.groupIds.mapNotNull(mapped::get).distinct()
            val variants = _state.value.catalogVariants[book.id].orEmpty()
            if (prior != null && variants.isNotEmpty() && prior.archiveKey != null) {
                val edition = restoreArchiveEdition(prior, book, bodies, variants, catalogBodies) ?: continue
                val merged = edition.copy(inShelf = prior.inShelf || book.inShelf, groupIds = (prior.groupIds + groupIds).distinct())
                // Missing edition files are immutable bundled text, verified above. Keep existing files intact.
                val missing = bodies.filterKeys { readParagraphs(book.id, it).isEmpty() }
                missing.forEach { (id, lines) -> writeParagraphs(book.id, id, lines) }
                next = next.copy(books = next.books.map { if (it.id == merged.id) merged else it })
            } else if (prior == null) {
                val ready = book.copy(groupIds = groupIds, chapters = book.chapters.map { chapter ->
                    chapter.copy(cached = chapter.id in bodies, paragraphCount = bodies[chapter.id]?.size ?: 0)
                })
                next = insert(next, ready, bodies)
                added++
            } else {
                // Only merge annotations for the identical edition. Never attach them to different prose.
                if (prior.archiveKey != book.archiveKey || prior.chapters.map { it.id } != book.chapters.map { it.id }) continue
                if (bodies.any { (chapterId, lines) -> readParagraphs(book.id, chapterId) != lines }) continue
                val newer = (book.lastOpenedAt ?: 0L) > (prior.lastOpenedAt ?: 0L)
                val updated = (if (newer) book else prior).copy(inShelf = prior.inShelf || book.inShelf,
                    groupIds = (prior.groupIds + groupIds).distinct(), chapters = prior.chapters)
                next = next.copy(books = next.books.map { if (it.id == updated.id) updated else it })
            }
            valid += book.id
        }
        val notes = (next.notes + payload.notes.filter { it.bookId in valid }).distinctBy { it.id }.sortedByDescending { it.createdAt }
        val marks = (next.marks + payload.marks.filter { it.bookId in valid }).distinctBy { it.id }
            .groupBy { it.bookId }.values.flatMap { it.take(100) }
        val activities = (next.activities + payload.activities.filter { it.bookId in valid }).distinctBy { it.id }.sortedByDescending { it.at }.take(200)
        val drafts = payload.noteDrafts.filterKeys { key ->
            val owner = key.substringAfter('|').substringBefore('|')
            (key.startsWith("new|") && owner in valid) || (key.startsWith("edit|") && notes.any { it.id == owner })
        }
        next = next.copy(notes = notes, marks = marks, activities = activities,
            noteDrafts = (drafts + next.noteDrafts).entries.toList().takeLast(64).associate { it.toPair() })
        if (includeSettings) {
            val rules = (next.textRules + payload.textRules.filter { it.bookId == null || it.bookId in valid }).distinctBy { it.id }
                .groupBy { it.bookId }.flatMap { (id, list) -> list.take(if (id == null) TextRules.MAX_GLOBAL else TextRules.MAX_PER_BOOK) }
            val appearance = payload.appearance ?: next.appearance
            next = next.copy(settings = payload.settings?.clamped() ?: next.settings, appearance = appearance,
                lastDayAppearance = if (appearance == "white" || appearance == "light") appearance else next.lastDayAppearance,
                presets = (next.presets + payload.presets).distinctBy { it.name.lowercase() }.distinctBy { it.id }.take(10), textRules = rules)
        }
        next to added
    }

    fun unmetered(): Boolean {
        val manager = connectivity ?: return false
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    internal suspend fun addMark(target: MarkTarget, color: String, note: String) = edit { file ->
        file.saveMark(target, color, note, ::readParagraphs) { nextId("mark") to clock() }
    }

    suspend fun deleteMark(mark: ReaderMark, undo: Boolean = false) = edit { file ->
        file.changeMarkRemoval(mark, undo, ::readParagraphs)
    }

    suspend fun clearCachedChapters(expected: Book, reading: Int, indexes: Set<Int>): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val snapshot = _state.value
            check(snapshot.loaded) { "本地书库暂时无法写入。" }
            val file = snapshot.file
            val book = app.justread.reader.ChapterCache.validateRemoval(expected, file, reading, indexes)
            val bodies = indexes.map { index ->
                check(!chapterLoads[(book.id.hashCode() * 31 + index).mod(chapterLoads.size)].isLocked) { "章节正在载入，稍后再试。" }
                chapterFile(book.id, book.chapters[index].id)
            }
            val updated = book.copy(chapters = book.chapters.mapIndexed { index, chapter ->
                if (index in indexes) chapter.copy(cached = false, paragraphCount = 0) else chapter
            })
            val next = file.copy(books = file.books.map { if (it.id == book.id) updated else it })
            // Never delete a body before the index change is durable. Keep the lock through deletion
            // so a newly downloaded replacement cannot be mistaken for the old body.
            store.write(next)
            _state.value = snapshot.copy(file = next, failure = null)
            bodies.forEach { AtomicFile(it).delete() }
            val removed = bodies.count { !it.exists() }
            check(removed == bodies.size) { "已清理 $removed 章，部分缓存文件未能删除。" }
            removed
        }
    }

    internal suspend fun setChangeSettings(options: app.justread.domain.ChangeSourceSettings) = edit { it.copy(changeSource = options) }

    internal suspend fun previewChanges(
        ids: List<String>, selected: Set<String>, options: app.justread.domain.ChangeSourceSettings,
        single: Boolean, keyword: String?, progress: (String) -> Unit,
    ): List<SourceChange> {
        val file = _state.value.file
        val byId = file.books.associateBy { it.id }
        val books = ids.map { byId[it]?.takeIf(Book::inShelf) ?: error("所选书籍已移出书架。") }
        val sources = file.sources.filter { it.url in selected && it.enabled }
        return planSourceChanges(books, sources, options,
            search = { source, title -> queries.search(source, title, 1) },
            load = { source, hit -> queries.catalog(source, hit, clock()) },
            single = single, keyword = keyword,
            measure = { current, source, candidate ->
                val i = matchEdition(current, candidate).index
                queries.content(source, candidate.chapters[i], candidate.chapters.getOrNull(i + 1)?.url).sumOf { it.length }
            }, progress = progress)
    }

    suspend fun switchSource(bookId: String, hit: SearchHit, mode: String, confirm: ConfirmChapter): Book? {
        val file = _state.value.file
        val original = file.books.find { it.id == bookId } ?: error("找不到这本书。")
        val source = file.sources.find { it.url == hit.sourceUrl && it.enabled } ?: error("当前书源未启用。")
        return applyChange(original, Candidate(source, queries.catalog(source, hit, clock())), mode, file.changeSource, confirm)
    }

    internal suspend fun applyChange(original: Book, picked: Candidate, mode: String,
        options: app.justread.domain.ChangeSourceSettings, confirm: ConfirmChapter,
    ): Book? = withContext(Dispatchers.IO) {
        val (source, candidate) = picked
        check(mode in setOf("book", "chapter", "copy") && candidate.sourceId == source.url && source.url != original.sourceId)
        fun checked(file: LibraryFile): Book {
            check(file.sources.any { it.url == source.url && it.enabled && it.rawJson == source.rawJson }) { "目标书源已变化，请重新查找。" }
            val book = file.books.find { it.id == original.id && it.inShelf } ?: error("这本书已移出书架。")
            check(book.sourceId == original.sourceId && book.url == original.url && book.chapterIndex == original.chapterIndex &&
                book.chapters.getOrNull(book.chapterIndex)?.id == original.chapters.getOrNull(original.chapterIndex)?.id) {
                "阅读章节或来源已改变，请重新查找。"
            }
            return book
        }
        checked(_state.value.file)
        val reset = mode == "book" && !options.migrateReadingProgress
        val start = if (reset) original.copy(chapterIndex = 0, chapters = emptyList()) else original
        val index = chooseChapter(start, candidate, confirm) ?: return@withContext null
        val target = candidate.chapters[index]
        val fetched = queries.content(source, target, candidate.chapters.getOrNull(index + 1)?.url)
        mutex.withLock {
            val snapshot = _state.value
            check(snapshot.loaded)
            val file = snapshot.file
            val current = checked(file)
            val mapped = if (reset) 0 to 0 else mapPosition(current, fetched)
            val next = when (mode) {
                "chapter" -> {
                    check(current.remote) { "本地书不支持只换一章。" }
                    val chapter = current.chapters[current.chapterIndex]
                    check(!chapter.locked && !chapter.volume) { "本章不支持替换。" }
                    val replacement = chapter.copy(id = nextId("chapter"), cached = true, paragraphCount = fetched.size)
                    val updated = current.copy(chapters = current.chapters.map { if (it.id == chapter.id) replacement else it },
                        paragraphIndex = mapped.first, characterOffset = mapped.second,
                        chapterFraction = paragraphFraction(fetched, mapped.first, mapped.second))
                    insert(file, updated, mapOf(replacement.id to fetched))
                }
                "copy" -> {
                    check(file.books.none { it.sourceId == source.url && it.url == candidate.url && it.inShelf }) { "这个版本已经在书架上。" }
                    val copy = candidate.copy(id = nextId("net"), chapterIndex = index, groupIds = current.groupIds,
                        paragraphIndex = mapped.first, characterOffset = mapped.second,
                        chapterFraction = paragraphFraction(fetched, mapped.first, mapped.second))
                    insert(file, copy, mapOf(target.id to fetched))
                }
                else -> {
                    val updated = file.rebindBook(current, candidate, index, fetched, mapped, options)
                    if (!options.deleteCachedChapters) writeParagraphs(current.id, target.id, fetched)
                    updated
                }
            }
            store.write(next)
            _state.value = snapshot.copy(file = next)
            if (mode == "book" && options.deleteCachedChapters && current.remote) {
                current.chapters.filter { it.cached }.forEach { AtomicFile(chapterFile(current.id, it.id)).delete() }
            }
            if (mode == "copy") next.books.first() else next.books.first { it.id == current.id }
        }
    }

    suspend fun switchArchive(bookId: String, variantId: String, confirm: ConfirmChapter): Book? = withContext(Dispatchers.IO) {
        val snapshot = _state.value
        val original = snapshot.file.books.find { it.id == bookId } ?: snapshot.catalog.find { it.id == bookId }
            ?: error("找不到这本书。")
        val edition = snapshot.catalogVariants[bookId]?.find { it.id == variantId } ?: error("找不到这个归档来源。")
        if (edition.metadataOnly) error("这个来源只收录了目录。")
        val index = chooseChapter(original, edition, confirm) ?: return@withContext null
        val body = catalogBodies[edition.id].orEmpty()[edition.chapters[index].id].orEmpty()
        if (body.isEmpty()) error("这个来源未收录对应章节的正文。")
        editValue { file ->
            val current = file.books.find { it.id == bookId } ?: original
            check(current.archiveKey == original.archiveKey && current.chapterIndex == original.chapterIndex &&
                current.chapters == original.chapters) { "阅读章节或来源已改变，请重新换源。" }
            val mapped = mapPosition(current, body)
            val updated = edition.copy(id = bookId, tocCount = current.tocCount.takeIf { it > 0 } ?: current.chapters.size,
                chapterIndex = index, paragraphIndex = mapped.first, characterOffset = mapped.second,
                chapterFraction = paragraphFraction(body, mapped.first, mapped.second), lastOpenedAt = current.lastOpenedAt,
                pinned = current.pinned, groupIds = current.groupIds, finished = current.finished, inShelf = true)
            val next = insert(file, updated, catalogBodies[edition.id].orEmpty())
            next to next.books.first { it.id == bookId }
        }
    }

    private fun mapPosition(original: Book, body: List<String>): Pair<Int, Int> {
        val chapter = original.chapters.getOrNull(original.chapterIndex) ?: return 0 to 0
        val old = readParagraphs(original.id, chapter.id).getOrNull(original.paragraphIndex) ?: return 0 to 0
        return findPassage(body, old, original.paragraphIndex, original.characterOffset)
    }

    suspend fun saveSubscription(name: String, url: String, type: Int) = edit { file ->
        var id = clock()
        while (file.subscriptions.any { it.id == id }) id++
        val last = file.subscriptions.maxOfOrNull { it.customOrder } ?: -1
        val added = SubscriptionDef(id, name.trim(), url.trim(), type, last.coerceAtMost(Int.MAX_VALUE - 1) + 1)
        file.copy(subscriptions = app.justread.rss.SubscriptionDefinitions.merge(file.subscriptions, listOf(added)))
    }

    suspend fun importSubscriptions(definitions: List<SubscriptionDef>) = edit { file ->
        file.copy(subscriptions = app.justread.rss.SubscriptionDefinitions.merge(file.subscriptions, definitions))
    }

    suspend fun deleteSubscriptions(selected: List<SubscriptionDef>): Int = editValue { file ->
        val remaining = file.subscriptions - selected.toSet()
        file.copy(subscriptions = remaining) to file.subscriptions.size.minus(remaining.size)
    }

    suspend fun deleteSubscription(id: Long) = edit { file ->
        file.copy(subscriptions = file.subscriptions.filterNot { it.id == id })
    }

    suspend fun fetchText(url: String, maxBytes: Int = 2 * 1024 * 1024): String = runInterruptible(Dispatchers.IO) {
        if (RuleEngine.origin(url) == null) error("地址必须是 HTTP(S)，不能带账号。")
        val transport = if (maxBytes <= 2 * 1024 * 1024) http else SourceHttp(timeoutMs = 35_000, maxBytes = maxBytes)
        transport.get(url, url)
    }

    suspend fun updateRuleField(url: String, section: String, field: String, value: String) = edit { file ->
        if (value.isBlank() || section !in setOf("ruleSearch", "ruleToc", "ruleBookInfo", "ruleContent")) return@edit file
        file.copy(sources = file.sources.map { source ->
            if (source.url != url) source
            else patchRule(source, section, field, value.trim())
        })
    }

    private fun patchRule(source: BookSource, section: String, field: String, value: String): BookSource {
        val root = json.parseToJsonElement(source.rawJson) as? kotlinx.serialization.json.JsonObject ?: return source
        val block = RuleEngine.ruleObject(source.rawJson, section)?.toMutableMap() ?: mutableMapOf()
        block[field] = kotlinx.serialization.json.JsonPrimitive(value)
        val updated = root.toMutableMap()
        updated[section] = kotlinx.serialization.json.JsonObject(block)
        return source.copy(rawJson = kotlinx.serialization.json.JsonObject(updated).toString())
    }

    suspend fun updateSubscription(id: Long, name: String, url: String, type: Int) = edit { file ->
        val saved = file.subscriptions.find { it.id == id } ?: error("找不到这条订阅定义。")
        val updated = saved.copy(name = name.trim(), url = url.trim(), type = type)
        file.copy(subscriptions = app.justread.rss.SubscriptionDefinitions.merge(file.subscriptions, listOf(updated)))
    }

    suspend fun moveSubscription(id: Long, up: Boolean) = edit { file ->
        val items = file.subscriptions.sortedBy { it.customOrder }.toMutableList()
        val index = items.indexOfFirst { it.id == id }
        val target = index + if (up) -1 else 1
        if (index < 0 || target !in items.indices) return@edit file
        val current = items[index]
        items[index] = items[target]
        items[target] = current
        file.copy(subscriptions = items.mapIndexed { order, item -> item.copy(customOrder = order) })
    }

    suspend fun updateContentRule(url: String, contentRule: String) =
        updateRuleField(url, "ruleContent", "content", contentRule)

    suspend fun updateSourceRules(url: String, bookList: String, chapterList: String, content: String) = edit { file ->
        file.copy(sources = file.sources.map { source ->
            if (source.url != url) return@map source
            var updated = source
            if (bookList.isNotBlank()) updated = patchRule(updated, "ruleSearch", "bookList", bookList.trim())
            if (chapterList.isNotBlank()) updated = patchRule(updated, "ruleToc", "chapterList", chapterList.trim())
            if (content.isNotBlank()) updated = patchRule(updated, "ruleContent", "content", content.trim())
            updated
        })
    }

    suspend fun updateSource(url: String, name: String, group: String, searchUrl: String, exploreUrl: String, comment: String) = edit { file ->
        file.copy(sources = file.sources.map { source ->
            if (source.url != url) source
            else source.copy(
                name = name.trim().ifBlank { source.name },
                group = group.trim(),
                searchUrl = searchUrl.trim(),
                exploreUrl = exploreUrl.trim(),
                comment = comment.trim(),
            )
        })
    }

    suspend fun explore(sourceUrl: String, pageUrl: String): List<SearchHit> {
        val source = _state.value.file.sources.find { it.url == sourceUrl && it.enabled && it.enabledExplore }
            ?: error("发现书源未启用。")
        return queries.explore(source, pageUrl)
    }

    suspend fun addTextRules(rules: List<TextRule>) = edit { file ->
        check(rules.isNotEmpty()) { "请选择要导入的规则。" }
        rules.fold(file) { next, rule -> next.withTextRule(rule.copy(id = nextId("rule"))) }
    }

    suspend fun saveTextRule(rule: TextRule) = edit { file ->
        val new = rule.id.isBlank()
        check(new || file.textRules.any { it.id == rule.id && it.bookId == rule.bookId }) { "这条规则已被移除。" }
        file.withTextRule(if (new) rule.copy(id = nextId("rule")) else rule)
    }

    suspend fun shiftTextRule(id: String, step: Int) = edit { it.shiftTextRule(id, step) }

    suspend fun deleteTextRule(id: String) = edit { file ->
        file.copy(textRules = file.textRules.filterNot { it.id == id })
    }

    suspend fun saveWebDav(endpoint: String) = edit { file ->
        file.copy(webDavEndpoint = WebDavOptions.validateEndpoint(endpoint))
    }

    suspend fun setWebDavAutomatic(enabled: Boolean) = edit { file ->
        file.copy(webDavAutomatic = enabled)
    }

    suspend fun saveRss(source: RssSource) = saveRssBatch(listOf(source))

    suspend fun saveRssBatch(sources: List<RssSource>) = edit { file ->
        if (sources.any { RuleEngine.origin(it.url) == null }) error("RSS 地址必须是 HTTP(S)，不能带账号。")
        file.copy(rssSources = (sources + file.rssSources).distinctBy { it.url }.sortedBy { it.customOrder })
    }

    suspend fun deleteRss(url: String) = edit { file ->
        file.copy(rssSources = file.rssSources.filterNot { it.url == url })
    }

    suspend fun updateCheckPlan(plan: SourceCheckPlan) = edit { file ->
        file.copy(checkPlan = plan.copy(intervalHours = plan.intervalHours.coerceIn(0, 24)))
    }

    suspend fun loadRss(source: RssSource, pageUrl: String): RssPage = withContext(Dispatchers.IO) {
        if (!RuleEngine.sameOrigin(source.url, pageUrl)) error("订阅页离开了声明的站点。")
        RssFeedParser.parse(http.get(pageUrl, source.url), source, pageUrl)
    }

    suspend fun loadArticle(source: RssSource, url: String): List<String> = withContext(Dispatchers.IO) {
        if (!RuleEngine.sameOrigin(source.url, url)) error("文章地址离开了订阅站点。")
        RssFeedParser.articleText(http.get(url, source.url), source, url)
    }

    suspend fun runDueChecks() {
        val plan = _state.value.file.checkPlan
        if (!plan.enabled || plan.intervalHours <= 0) return
        if (clock() - plan.lastRunAt < plan.intervalHours * 3_600_000L) return
        checkSources(null)
    }

    internal suspend fun setSourceListSort(sort: String) = edit { it.copy(sourceListSort = sort) }

    internal suspend fun groupSourcesByDomain(enabled: Boolean) = edit { it.copy(sourceListGroupByDomain = enabled) }

    internal suspend fun moveSource(url: String, move: SourceMove, anchor: String?) = edit { file ->
        file.moveSource(url, move, anchor)
    }

    internal suspend fun changeSources(selected: List<BookSource>, change: SourceListChange): Int =
        editValue { it.changeSources(selected, change) }

    private val sourceCheckLock = Mutex()

    suspend fun checkSources(urls: Set<String>?): Int {
        val file = _state.value.file
        if (urls != null) return checkSources(file.sources.filter { it.url in urls }) {}
        val plan = file.checkPlan
        if (!plan.enabled || plan.intervalHours <= 0 || clock() - plan.lastRunAt < plan.intervalHours * 3_600_000L) return 0
        return checkSources(file.scheduledSources(), plan) {}
    }

    internal suspend fun checkSources(
        selected: List<BookSource>,
        scheduled: SourceCheckPlan? = null,
        progress: suspend (Int) -> Unit,
    ): Int {
        if (selected.isEmpty()) return 0
        check(sourceCheckLock.tryLock()) { "已有书源正在检测。" }
        try {
            val plan = scheduled ?: _state.value.file.checkPlan
            val results = runSourceChecks(
                selected,
                latest = {
                    val live = _state.value.file
                    if (scheduled != null && live.checkPlan != scheduled) live.copy(sources = emptyList()) else live
                },
                check = { SourceHealth.check(it, http, plan.keyword.ifBlank { "的" }, plan.retryTransient) },
                clock = clock,
                progress = progress,
            )
            val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
            return editValue { file ->
                if (job?.isActive == false || (scheduled != null && file.checkPlan != scheduled)) return@editValue file to 0
                val valid = file.currentChecks(results)
                val byUrl = valid.associateBy { it.source.url }
                val sources = file.sources.map { source ->
                    val result = byUrl[source.url] ?: return@map source
                    applyHealth(source, result.verdict, result.elapsed)
                }
                val records = valid.asReversed().take(100).map { (source, verdict, elapsed) ->
                    SourceCheckRecord(
                        id = nextId("check"), sourceUrl = source.url, sourceName = source.name, at = clock(),
                        status = verdict.status, stage = verdict.stage, summary = verdict.summary,
                        elapsedMs = elapsed, retries = verdict.retries,
                    )
                }
                file.copy(
                    sources = sources,
                    checkHistory = (records + file.checkHistory).take(100),
                    checkPlan = if (scheduled == null) file.checkPlan else scheduled.copy(lastRunAt = clock()),
                ) to valid.size
            }
        } finally {
            sourceCheckLock.unlock()
        }
    }

    private fun applyHealth(source: BookSource, verdict: HealthVerdict, elapsed: Long): BookSource {
        val groups = source.group.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() && !SourceHealth.isHealthTag(it) }
        val comment = source.comment.lineSequence().filterNot { it.trim().startsWith("// Error:") }.joinToString("\n").trim()
        val tag = verdict.tag
        return source.copy(
            group = (groups + listOfNotNull(tag)).joinToString(","),
            comment = if (verdict.status == "passed") comment else "$comment\n// Error: ${verdict.stage} ${verdict.summary}".trim(),
            respondTimeMs = elapsed,
        )
    }

    private fun insert(file: LibraryFile, book: Book, bodies: Map<String, List<String>>): LibraryFile {
        bodies.forEach { (chapterId, paragraphs) -> writeParagraphs(book.id, chapterId, paragraphs) }
        val completeLocal = !book.remote && book.chapters.isNotEmpty() && book.tocCount <= book.chapters.size &&
            book.chapters.all { !bodies[it.id].isNullOrEmpty() }
        val cached = book.copy(
            localChapterLengths = if (completeLocal) book.chapters.map { bodies.getValue(it.id).textLength() } else emptyList(),
            chapters = book.chapters.map { chapter ->
                if (chapter.id in bodies) chapter.copy(cached = true, paragraphCount = bodies.getValue(chapter.id).size)
                else chapter
            },
        )
        return file.copy(books = listOf(cached) + file.books.filterNot { it.id == cached.id })
    }

    private suspend fun edit(block: (LibraryFile) -> LibraryFile) {
        editValue { file -> block(file) to Unit }
    }

    private suspend fun <T> editValue(block: (LibraryFile) -> Pair<LibraryFile, T>): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            val snapshot = _state.value
            if (!snapshot.loaded) error("本地书库暂时无法写入。")
            val (next, value) = block(snapshot.file)
            if (next != snapshot.file) {
                store.write(next)
                _state.value = snapshot.copy(file = next, failure = null)
            }
            value
        }
    }



    private fun writeAtomic(target: AtomicFile, bytes: ByteArray) {
        val writer = target.startWrite()
        try {
            writer.write(bytes)
            target.finishWrite(writer)
        } catch (failure: Exception) {
            target.failWrite(writer)
            throw failure
        }
    }

    private fun loadCatalog(): List<Book> {
        val text = assets.open("books/catalog.json").bufferedReader().use { it.readText() }
        val items = json.decodeFromString<List<CatalogDto>>(text)
        return items.map { dto ->
            val chapters = if (!dto.contentAsset.isNullOrBlank()) {
                val path = dto.contentAsset.removePrefix("assets/")
                parseChapters(assets.open(path).bufferedReader().use { it.readText() })
            } else {
                dto.chapters
            }
            val normalized = chapters.mapIndexed { index, chapter ->
                chapter.copy(id = chapter.id.ifBlank { "${dto.id}-$index" })
            }
            catalogBodies[dto.id] = normalized.associate { it.id to it.paragraphs }
            Book(
                id = dto.id,
                title = dto.title,
                author = dto.author,
                description = dto.description,
                category = dto.category,
                coverStyle = dto.coverStyle,
                sourceLabel = dto.sourceLabel,
                addedAt = runCatching { java.time.Instant.parse(dto.addedAt).toEpochMilli() }.getOrDefault(0L),
                isExcerpt = dto.isExcerpt,
                provenance = dto.provenance,
                chapters = normalized.map {
                    ChapterMeta(id = it.id, title = it.title, paragraphCount = it.paragraphs.size, cached = true)
                },
            )
        }
    }

    private fun parseChapters(text: String): List<CatalogChapterDto> {
        val element = json.parseToJsonElement(text)
        if (element is JsonArray) {
            return json.decodeFromJsonElement<List<CatalogChapterDto>>(element)
        }
        val chapters = (element as? JsonObject)?.get("chapters") ?: return emptyList()
        return json.decodeFromJsonElement(chapters)
    }

    private fun writeParagraphs(bookId: String, chapterId: String, paragraphs: List<String>) {
        val file = chapterFile(bookId, chapterId)
        file.parentFile?.mkdirs()
        writeAtomic(AtomicFile(file), paragraphs.joinToString("\u001e") { it.replace('\u001e', ' ') }.toByteArray(Charsets.UTF_8))
    }

    private fun chapterFile(bookId: String, chapterId: String): File =
        File(chapterDir(bookId), "${safe(chapterId)}.txt")

    private fun chapterDir(bookId: String) = File(root, "chapters/${safe(bookId)}")

    private fun safe(id: String): String {
        if (id.length in 1..96 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return id
        return MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun safeOffset(text: String, offset: Int): Int {
        val limit = offset.coerceIn(0, text.length)
        return if (limit in 1 until text.length && text[limit].isLowSurrogate() && text[limit - 1].isHighSurrogate()) limit - 1 else limit
    }

    private fun paragraphFraction(body: List<String>, paragraph: Int, character: Int): Float {
        val size = body.sumOf { it.length }.coerceAtLeast(1)
        return ((body.take(paragraph).sumOf { it.length } + character).toFloat() / size).coerceIn(0f, 1f)
    }

    private fun nextId(prefix: String): String {
        sequence += 1
        return "$prefix-${clock()}-$sequence"
    }
}

@Serializable
private data class CatalogDto(
    val id: String,
    val title: String,
    val author: String = "佚名",
    val description: String = "",
    val category: String = "文学",
    val coverStyle: Int = 0,
    val sourceLabel: String = "本地公版",
    val isExcerpt: Boolean = true,
    val provenance: String = "",
    val addedAt: String = "",
    val contentAsset: String? = null,
    val chapters: List<CatalogChapterDto> = emptyList(),
)

@Serializable
private data class CatalogChapterDto(
    val id: String = "",
    val title: String = "正文",
    val paragraphs: List<String> = emptyList(),
)
