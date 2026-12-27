package app.justread.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.AtomicFile
import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.domain.BookSource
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
import app.justread.source.RuleSession
import app.justread.source.SourceHealth
import app.justread.reader.sameChapter
import app.justread.reader.textLength
import app.justread.reader.localFraction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.coroutineScope
import app.justread.importing.ImportedBook
import app.justread.source.SearchHit
import app.justread.source.SourceDraft
import app.justread.source.SourceHttp
import app.justread.source.SourceImport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/** 目前可见的用户书库，旧归档只从实际恢复过的版本中选择。 */
data class LibrarySnapshot(
    val loaded: Boolean = false,
    val failure: String? = null,
    val file: LibraryFile = LibraryFile(),
) {
    val catalogVariants get() = file.archiveEditions
}

/** 一次搜索当前页的来源进度。失败和没有命中的来源都计入已完成。 */
data class SearchProgress(val done: Int, val total: Int, val failures: Int, val error: String? = null)

/**
 * 启动读取用户书库，并完成一次性外观迁移。
 * 迁移只在标记缺失且外观是旧固定值时改写索引；保存失败时保留磁盘上的原数据与标记，下次启动再试。
 * 保存失败时返回未迁移的原书库、不抛异常；索引损坏仍由 open() 抛出。
 */
internal fun LibraryStore.openWithMigratedAppearance(): LibraryFile {
    val saved = open()
    val migrated = saved.withMigratedAppearance() ?: return saved
    return try {
        write(migrated)
        migrated
    } catch (_: Exception) {
        saved
    }
}

/** 同时进行的搜索请求数：足够覆盖大量书源，又不按书源数创建协程或连接。 */
private const val SEARCH_WORKERS = 24

/** 超过原 20 MiB 上限的书源包下载放宽截止时间；普通请求保持短超时。 */
private const val LARGE_FETCH_BYTES = 20 * 1024 * 1024
private const val LARGE_FETCH_TIMEOUT_MS = 300_000

class LibraryRepository(
    context: Context,
    private val http: SourceHttp = SourceHttp(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    // Application 在主线程创建仓库。等 load() 进入 IO 后再访问目录，创建失败允许重试。
    private val root by lazy {
        File(checkNotNull(context.filesDir), "library").apply { check(mkdirs() || isDirectory) }
    }
    private val connectivity: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val queries = SourceQueries(http)
    private val store by lazy { LibraryStore(root) }
    private val chapterLoads = Array(64) { Mutex() }
    private val _state = MutableStateFlow(LibrarySnapshot())
    val state: StateFlow<LibrarySnapshot> = _state.asStateFlow()
    private var sequence = 0

    fun markLoadFailed(reason: String?) {
        _state.value = _state.value.copy(loaded = false, failure = reason)
    }

    /** 启动只读取用户书库，并顺带完成一次性外观迁移。无索引才创建空库，解析失败不能按首次安装处理。 */
    suspend fun load() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_state.value.loaded) return@withLock
            val saved = try {
                store.openWithMigratedAppearance()
            } catch (_: Exception) {
                error("无法打开本地书库，原有数据已保留。请检查存储空间后重试。")
            }
            val file = saved.copy(welcomeDone = true, settings = saved.settings.clamped(), books = saved.books.map(::upgradeLocalProgress))
            _state.value = LibrarySnapshot(loaded = true, file = file.withLegacyActivitySources())
        }
    }

    // 早期本地选段没有记录章节长度。只从已持有的原文恢复分母，不再依赖样书资源。
    private fun upgradeLocalProgress(book: Book): Book {
        if (book.archiveKey != "local" || book.localChapterLengths.isNotEmpty() || book.chapterIndex !in book.chapters.indices) return book
        val bodies = book.chapters.map { readParagraphs(book.id, it.id) }
        if (bodies.any { it.isEmpty() }) return book
        return book.copy(localChapterLengths = bodies.map { it.textLength() },
            chapterFraction = bodies[book.chapterIndex].localFraction(book.paragraphIndex, book.characterOffset))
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
                book.withSavedPosition(chapterIndex, paragraphIndex, characterOffset, body, clock())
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

    /** 后台窗口和批量缓存按原目录绑定请求，等待章节锁时发生换源也不会读取新目录的同一序号。 */
    internal suspend fun cacheChapter(expected: Book, index: Int, source: BookSource): List<String> =
        loadChapter(expected.id, index, userInitiated = false, refresh = false, expected = expected, expectedSource = source)

    private suspend fun loadChapter(
        bookId: String, index: Int, userInitiated: Boolean, refresh: Boolean,
        expected: Book? = null, expectedSource: BookSource? = null,
    ): List<String> =
        withContext(Dispatchers.IO) {
            val lock = chapterLoads[(bookId.hashCode() * 31 + index).mod(chapterLoads.size)]
            lock.withLock {
                val file = _state.value.file
                val book = file.books.find { it.id == bookId } ?: error("找不到这本书。")
                check(expected == null || expected.sameChapter(book, index) && expected.chapters.size == book.chapters.size) {
                    "书籍来源或目录已变化。"
                }
                val chapter = book.chapters.getOrNull(index) ?: error("没有这一章。")
                if (chapter.volume && chapter.url == null) return@withLock listOf(chapter.title)
                val sourceId = chapter.sourceId ?: book.sourceId
                val cached = if (chapter.cached) readParagraphs(bookId, chapter.id) else emptyList()
                if (cached.isNotEmpty() && (!refresh || sourceId == null)) return@withLock cached
                if (!userInitiated && file.settings.wifiOnlyDownloads && !wifiConnected()) return@withLock emptyList()
                if (sourceId == null) error("这一章只收录了目录，本机没有正文。")
                val source = file.sources.find { it.url == sourceId && it.enabled }
                    ?: error("当前书源已停用或移除，可以换源或继续读已缓存正文。")
                check(expectedSource == null || expectedSource.url == source.url && expectedSource.rawJson == source.rawJson) {
                    "书源规则已变化。"
                }
                val bookSource = chapter.sourceId == null
                val fetched = queries.content(
                    source,
                    chapter,
                    book.chapters.getOrNull(index + 1)?.url,
                    if (bookSource) book.sourceVariables else chapter.sourceVariables,
                )
                edit { latest ->
                    val current = latest.books.find { it.id == bookId }
                        ?: error("目录已经变化，本次加载已取消。")
                    check(book.sameChapter(current, index)) { "目录已经变化，本次加载已取消。" }
                    check(latest.sources.any { it.url == source.url && it.enabled && it.rawJson == source.rawJson }) {
                        "书源规则已变化，本次加载已取消。"
                    }
                    writeParagraphs(bookId, chapter.id, fetched.paragraphs)
                    latest.copy(books = latest.books.map { saved ->
                        if (saved.id != bookId) saved else saved.copy(
                            chapters = saved.chapters.mapIndexed { at, meta ->
                                if (at != index) {
                                    meta
                                } else {
                                    meta.copy(
                                        cached = true,
                                        paragraphCount = fetched.paragraphs.size,
                                        sourceVariables = if (bookSource) {
                                            meta.sourceVariables
                                        } else {
                                            RuleSession(meta.sourceVariables + fetched.variables).snapshot()
                                        },
                                    )
                                }
                            },
                            sourceVariables = if (bookSource) {
                                RuleSession(current.sourceVariables + fetched.variables).snapshot()
                            } else {
                                saved.sourceVariables
                            },
                        )
                    })
                }
                fetched.paragraphs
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
                chapterId = chapter.id, sourceId = chapter.sourceOf(book), paragraphFingerprint = ReaderMark.fingerprint(raw))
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

    /** 只记住用户主动打开的媒体的本机进度。 */
    internal suspend fun saveMediaPosition(key: String, position: Int) = edit { it.withMediaPosition(key, position) }

    suspend fun setShelfGrid(grid: Boolean) = edit { it.copy(shelfGrid = grid) }

    /** 0 表示使用原来的自适应列数，设置列数不覆盖网格和列表的偏好。 */
    suspend fun setShelfColumns(count: Int) = edit { file ->
        require(count == 0 || count in 2..4) { "书架列数无效。" }
        file.copy(shelfColumns = count)
    }

    /** 在最新快照修改备注，避免从详情页的旧书籍对象写回过期进度。 */
    suspend fun saveBookRemark(id: String, remark: String) = edit { it.withBookRemark(id, remark) }

    /** 在跟随系统、白天、夜晚之间切换外观，不改写手选纸色。 */
    suspend fun setAppearance(mode: String) = edit { it.withAppearance(mode) }

    /** 昵称写入本地索引，与书架及其他阅读数据一起持久化。 */
    suspend fun setProfileName(name: String) = edit { it.withProfileName(name) }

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

    /** 只移除目标词，保留并发新增的历史记录。 */
    suspend fun removeSearchHistory(keyword: String) = edit { it.copy(searchHistory = it.searchHistory - keyword) }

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

    suspend fun createGroup(name: String): String = editValue { file ->
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty() || clean.length > 24) error("分组名称需要 1 到 24 个字。")
        if (file.groups.size >= 32) error("最多 32 个分组。")
        val group = ShelfGroup(nextId("group"), clean, clock())
        file.copy(groups = file.groups + group) to group.id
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

    /** 只派发本次明确指定的来源；即使结果为空也返回来源地址，便于停下后继续。 */
    internal suspend fun search(
        keyword: String, page: Int, scope: Set<String>,
        onResult: (String, Result<List<SearchHit>>) -> Unit,
    ): Unit = coroutineScope {
        if (keyword.isBlank() || scope.isEmpty()) return@coroutineScope
        val sources = _state.value.file.sources.filter { it.enabled && it.searchUrl.isNotBlank() && it.url in scope }
        val responses = Channel<Pair<String, Result<List<SearchHit>>>>(8)
        val queue = java.util.concurrent.atomic.AtomicInteger()
        // 不随书源数量创建协程。暂停取消整组工作，已经交付的来源不再派发。
        repeat(minOf(sources.size, SEARCH_WORKERS)) {
            launch {
                while (true) {
                    val source = sources.getOrNull(queue.getAndIncrement()) ?: break
                    val result = try { Result.success(queries.search(source, keyword, page)) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { Result.failure(failure) }
                    responses.send(source.url to result)
                }
            }
        }
        repeat(sources.size) {
            val (url, response) = responses.receive()
            onResult(url, response)
        }
    }

    suspend fun preview(hit: SearchHit): Book {
        val file = _state.value.file
        val source = file.sources.firstOrNull { it.url == hit.sourceUrl && it.enabled } ?: error("当前书源未启用。")
        return file.books.find { it.sourceId == source.url && it.url == hit.bookUrl } ?: queries.catalog(source, hit, clock())
    }

    /** 提交网络书入架，返回保存的书以及本次是否新加入书架。 */
    internal suspend fun addPreview(candidate: Book): Pair<Book, Boolean> = editValue { file ->
        val ready = file.bookForAddition(candidate) { nextId("net") }
        val alreadyInShelf = file.books.any { it.id == ready.id && it.inShelf }
        if (alreadyInShelf) file to (ready to false) else insert(file, ready, emptyMap()) to (ready to true)
    }

    /** 入架后的可选下载。陈旧请求和不再有效的书源不会改写封面。 */
    internal suspend fun fetchShelfCover(book: Book) {
        val file = _state.value.file
        val address = book.pendingShelfCoverUrl() ?: return
        val source = file.sources.firstOrNull { it.url == book.sourceId && it.enabled } ?: return
        if (file.books.none { it.acceptsShelfCover(book) }) return
        val bytes = queries.fetchCover(source, address)
        saveCover(book, source, address, bytes, automatic = true)
    }

    /** 手动刷新允许重新解析封面地址；失败时保留当前封面。 */
    suspend fun refreshCover(book: Book) {
        val source = _state.value.file.sources.firstOrNull { it.url == book.sourceId && it.enabled } ?: error("当前书源未启用。")
        val (url, bytes) = queries.refreshCover(source, book)
        saveCover(book, source, url, bytes, automatic = false)
    }

    private suspend fun saveCover(book: Book, source: BookSource, url: String, bytes: ByteArray, automatic: Boolean) = edit { file ->
        val current = file.books.firstOrNull { it.id == book.id && it.sourceId == source.url && it.url == book.url }
        val enabled = file.sources.any { it.url == source.url && it.enabled && it.rawJson == source.rawJson }
        if (automatic && (current?.acceptsShelfCover(book) != true || !enabled)) return@edit file
        check(current != null && enabled) { "书源或书籍已变化，请重新刷新。" }
        val updated = current.copy(coverUrl = url, coverRevision = maxOf(clock(), current.coverRevision + 1, 1))
        val target = checkNotNull(coverFile(root, updated))
        target.baseFile.parentFile?.mkdirs()
        writeAtomic(target, bytes)
        file.copy(books = file.books.map { if (it.id == current.id) updated else it })
    }

    /** 记录成功打开的章节，返回前台计时所绑定的足迹 ID。 */
    suspend fun record(book: Book, chapterIndex: Int, type: String): String? = editValue { file ->
        val chapter = book.chapters.getOrNull(chapterIndex) ?: return@editValue file to null
        val current = file.books.firstOrNull { it.id == book.id } ?: return@editValue file to null
        val live = current.chapters.getOrNull(chapterIndex)
        if (live?.id != chapter.id || live.sourceOf(current) != chapter.sourceOf(book)) return@editValue file to null
        val entry = ActivityEntry(
            id = nextId("act"), bookId = book.id, sourceId = chapter.sourceOf(book),
            chapterIndex = chapterIndex, chapterId = chapter.id, type = type, at = clock(), durationMillis = 0,
        )
        val zone = java.time.ZoneId.systemDefault()
        val recent = file.activities.lastConsecutiveVisit(entry, zone)
        if (recent != null) return@editValue file to recent.id
        file.copy(activities = (listOf(entry) + file.activities).take(200)) to entry.id
    }

    /** 通过原有原子提交通道保存前台时段，不更改阅读锚点。 */
    suspend fun addReadingTime(visitId: String, endAt: Long, elapsed: Long) = edit { file ->
        file.withReadingTime(visitId, endAt, elapsed)
    }

    fun exportBackup(password: CharArray?): ByteArray =
        BackupCodec.encode(_state.value.file.localBackup(::readParagraphs), password)

    /** 合并用户提供的本地书库和记录，只有旧版的已知目录及正文可跨归档恢复。 */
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
            if (book.id == "dushu_honglou" && book.archiveKey != null) {
                val edition = restoreArchiveEdition(prior, book, bodies) ?: continue
                val merged = edition.copy(inShelf = prior?.inShelf == true || book.inShelf,
                    groupIds = (prior?.groupIds.orEmpty() + groupIds).distinct())
                // 旧版目录合并时不覆盖设备上已有的正文，也不生成用户从未持有的其他版本。
                val missing = bodies.filterKeys { readParagraphs(book.id, it).isEmpty() }
                missing.forEach { (id, lines) -> writeParagraphs(book.id, id, lines) }
                if (prior == null) added++
                next = next.withRestoredArchive(prior, book, merged)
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
                    groupIds = (prior.groupIds + groupIds).distinct(), chapters = prior.chapters,
                    remark = prior.remark.ifBlank { book.remark })
                next = next.copy(books = next.books.map { if (it.id == updated.id) updated else it })
            }
            valid += book.id
        }
        val notes = (next.notes + payload.notes.filter { it.bookId in valid }).distinctBy { it.id }.sortedByDescending { it.createdAt }
        val marks = (next.marks + payload.marks.filter { it.bookId in valid }).distinctBy { it.id }
            .groupBy { it.bookId }.values.flatMap { it.take(100) }
        val activities = mergeActivityTimes(next.activities, payload.activities.filter { it.bookId in valid })
        val drafts = payload.noteDrafts.filterKeys { key ->
            val owner = key.substringAfter('|').substringBefore('|')
            (key.startsWith("new|") && owner in valid) || (key.startsWith("edit|") && notes.any { it.id == owner })
        }
        next = next.copy(notes = notes, marks = marks, activities = activities,
            noteDrafts = (drafts + next.noteDrafts).entries.toList().takeLast(64).associate { it.toPair() })
        next = next.withLegacyActivitySources().withRestoredSettings(payload, includeSettings, valid)
        next to added
    }

    /**
     * “仅 Wi-Fi 下载”的门禁：只认没有 VPN、没有蜂窝的 Wi-Fi 传输。
     * VPN 会把流量转走，不能当作省流量的 Wi-Fi；以太网也不算 Wi-Fi。
     * 没有活动网络或网络能力不可用时返回 false。
     */
    fun wifiConnected(): Boolean {
        val manager = connectivity ?: return false
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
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

    /** 预览换源候选。[resetPosition] 为 true 时按整本换源口径取字数起点：还须 options.migrateReadingProgress 为 false 才从书首（卷首）测，否则按当前章；只影响字数排序，不写阅读位置。 */
    internal suspend fun previewChanges(
        ids: List<String>, selected: Set<String>, options: app.justread.domain.ChangeSourceSettings,
        single: Boolean, keyword: String?, progress: (String) -> Unit,
        onPreview: (SourceChange) -> Unit = {},
        skip: Set<String> = emptySet(),
        onSourceDone: (String, Boolean) -> Unit = { _, _ -> },
        resetPosition: Boolean = false,
    ): List<SourceChange> {
        val file = _state.value.file
        val byId = file.books.associateBy { it.id }
        val books = ids.map { byId[it]?.takeIf(Book::inShelf) ?: error("所选书籍已移出书架。") }
        val sources = file.sources.filter { it.url in selected && it.enabled }
        return planSourceChanges(books, sources, options,
            search = { source, title -> queries.search(source, title, 1) },
            load = { source, hit -> queries.catalog(source, hit, clock(), allowMetadataOnly = single) },
            single = single, keyword = keyword, resetPosition = resetPosition,
            measure = { source, candidate, index ->
                val chapter = candidate.chapters[index]
                queries.content(
                    source, chapter, candidate.chapters.getOrNull(index + 1)?.url, candidate.sourceVariables,
                ).paragraphs.sumOf { paragraph ->
                    paragraph.codePoints().filter { !Character.isWhitespace(it) && !Character.isSpaceChar(it) }.count().toInt()
                }
            }, progress = progress, onPreview = onPreview, skip = skip, onSourceDone = onSourceDone)
    }

    suspend fun switchSource(bookId: String, hit: SearchHit, mode: String, confirm: ConfirmChapter): Book? {
        val file = _state.value.file
        val original = file.books.find { it.id == bookId } ?: error("找不到这本书。")
        val source = file.sources.find { it.url == hit.sourceUrl && it.enabled } ?: error("当前书源未启用。")
        return applyChange(
            original,
            Candidate(source, queries.catalog(source, hit, clock())),
            mode,
            file.changeSource,
            confirm,
        )?.book
    }

    /** 缓存目录仅用于选源展示；应用时只重载选中的来源，取得最新目录和规则变量。 */
    internal suspend fun reloadSourceCandidate(original: Book, cached: Candidate, checkAuthor: Boolean): Candidate {
        val source = _state.value.file.sources.firstOrNull {
            it.enabled && it.url == cached.source.url && it.rawJson == cached.source.rawJson && it.searchUrl == cached.source.searchUrl
        } ?: error("目标书源已变化，请重新查找。")
        val prior = cached.book
        val url = prior.url ?: error("书籍地址已失效，请重新查找。")
        val hit = SearchHit(source.url, source.name, prior.title, prior.author, url, prior.description,
            prior.coverUrl, prior.category, prior.wordCount, prior.latestChapter)
        val loaded = queries.catalog(source, hit, clock(), allowMetadataOnly = true)
        val author = original.author.matchKey()
        check(loaded.title.matchKey() == original.title.matchKey() && (!checkAuthor || author.isEmpty() || loaded.author.matchKey().contains(author))) {
            "书籍信息已变化，请重新查找。"
        }
        return Candidate(source, loaded)
    }

    /** 校验目标正文并提交换源；低置信时等待用户确认，拒绝或取消均不进入写入阶段。 */
    internal suspend fun applyChange(original: Book, picked: Candidate, mode: String,
        options: app.justread.domain.ChangeSourceSettings, confirm: ConfirmChapter,
        compare: ConfirmChapterComparison? = null,
    ): ChangeResult? = withContext(Dispatchers.IO) {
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
        val reset = resetsReadingProgress(mode, options)
        val start = sourceChangeStart(original, mode, options)
        val confirmFetched: (suspend (Int, List<String>) -> Boolean)? =
            if (compare == null) null else { index, body ->
                val current = checked(_state.value.file)
                val paragraph = current.chapters.getOrNull(current.chapterIndex)?.let {
                    readParagraphs(current.id, it.id).getOrNull(current.paragraphIndex)
                }
                compare(chapterComparison(current, candidate, index, paragraph, body, reset))
            }
        val (index, fetched) = prepareSourceChapter(start, candidate, confirm, compare = confirmFetched) { target, nextUrl ->
            queries.content(source, target, nextUrl, candidate.sourceVariables).paragraphs
        } ?: return@withContext null
        val target = candidate.chapters[index]
        // 对话框不持锁。提交前重新校验书籍和书源，并按最新的本地进度定位。
        mutex.withLock {
            val snapshot = _state.value
            check(snapshot.loaded)
            val file = snapshot.file
            val current = checked(file)
            val mapped = if (reset) 0 to 0 else mapPosition(current, fetched)
            currentCoroutineContext().ensureActive()
            var unmigratedMarks = 0
            var unmigratedNotes = 0
            val next = when (mode) {
                "chapter" -> {
                    check(current.remote) { "本地书不支持只换一章。" }
                    val chapter = current.chapters[current.chapterIndex]
                    check(!chapter.locked && !chapter.volume) { "本章不支持替换。" }
                    val replacement = chapter.copy(
                        id = nextId("chapter"),
                        cached = true,
                        paragraphCount = fetched.size,
                        url = target.url,
                        sourceId = source.url,
                        sourceVariables = RuleSession(candidate.sourceVariables).snapshot(),
                    )
                    val updated = current.copy(
                        chapters = current.chapters.map { if (it.id == chapter.id) replacement else it },
                        paragraphIndex = mapped.first,
                        characterOffset = mapped.second,
                        chapterFraction = paragraphFraction(fetched, mapped.first, mapped.second),
                    )
                    val rebound = insert(file, updated, mapOf(replacement.id to fetched)).rebindChapterAnnotations(
                        bookId = current.id,
                        oldChapter = chapter,
                        oldChapterIndex = current.chapterIndex,
                        newChapter = replacement,
                        newChapterIndex = current.chapterIndex,
                        newSourceId = source.url,
                        body = fetched,
                    )
                    unmigratedMarks = rebound.unmigratedMarks
                    unmigratedNotes = rebound.unmigratedNotes
                    rebound.file
                }
                "copy" -> {
                    check(file.books.none { it.sourceId == source.url && it.url == candidate.url && it.inShelf }) { "这个版本已经在书架上。" }
                    val copy = candidate.copy(id = nextId("net"), chapterIndex = index, groupIds = current.groupIds,
                        paragraphIndex = mapped.first, characterOffset = mapped.second,
                        chapterFraction = paragraphFraction(fetched, mapped.first, mapped.second))
                    insert(file, copy, mapOf(target.id to fetched))
                }
                else -> {
                    val hasLocalCover = current.coverRevision != 0L && coverFile(root, current)?.baseFile?.isFile == true
                    val updated = file.rebindBook(
                        current,
                        candidate,
                        index,
                        fetched,
                        mapped,
                        options,
                        hasLocalCover = hasLocalCover,
                        onUnmigrated = { unmigratedMarks = it },
                    )
                    if (!options.deleteCachedChapters) writeParagraphs(current.id, target.id, fetched)
                    updated
                }
            }
            store.write(next)
            _state.value = snapshot.copy(file = next)
            if (mode == "book" && options.deleteCachedChapters && current.remote) {
                current.chapters.filter { it.cached }.forEach { AtomicFile(chapterFile(current.id, it.id)).delete() }
            }
            ChangeResult(
                book = if (mode == "copy") next.books.first() else next.books.first { it.id == current.id },
                unmigratedMarks = unmigratedMarks,
                unmigratedNotes = unmigratedNotes,
            )
        }
    }

    /** 仅切换本机已有的归档目录和正文，保留原来的进度分母与书籍归属；若新目录有新增可读尾章则撤销完读标记。 */
    suspend fun switchArchive(bookId: String, variantId: String, confirm: ConfirmChapter): Book? = withContext(Dispatchers.IO) {
        val snapshot = _state.value
        val original = snapshot.file.books.find { it.id == bookId } ?: error("找不到这本书。")
        val edition = snapshot.catalogVariants[bookId]?.find { it.id == variantId } ?: error("找不到这个归档来源。")
        val index = chooseChapter(original, edition, confirm) ?: return@withContext null
        editValue { file ->
            val current = file.books.find { it.id == bookId }
            check(current == original && edition in file.archiveEditions[bookId].orEmpty()) { "阅读章节或来源已改变，请重新换源。" }
            val body = readParagraphs(bookId, edition.chapters[index].id)
            check(body.isNotEmpty()) { "这个来源未收录对应章节的正文。" }
            val mapped = mapPosition(original, body)
            val updated = edition.copy(id = bookId, tocCount = original.tocCount, addedAt = original.addedAt,
                chapterIndex = index, paragraphIndex = mapped.first, characterOffset = mapped.second,
                chapterFraction = paragraphFraction(body, mapped.first, mapped.second), lastOpenedAt = original.lastOpenedAt,
                pinned = original.pinned, groupIds = original.groupIds, remark = original.remark,
                finished = original.finished && !hasNewReadableTail(original, edition, index) { !it.volume && !it.locked },
                inShelf = true,
                sourceVariables = emptyMap())
            val oldChapter = original.chapters.getOrNull(original.chapterIndex)
            val rebound = if (oldChapter == null) {
                ChapterAnnotationRebind(file, 0)
            } else {
                val newChapter = updated.chapters[index]
                file.rebindChapterAnnotations(
                    bookId = bookId,
                    oldChapter = oldChapter,
                    oldChapterIndex = original.chapterIndex,
                    newChapter = newChapter,
                    newChapterIndex = index,
                    newSourceId = newChapter.sourceOf(updated),
                    body = body,
                )
            }
            file.copy(
                books = file.books.map { if (it.id == bookId) updated else it },
                notes = rebound.file.notes,
                marks = rebound.file.marks,
            ) to updated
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
        val transport = if (maxBytes <= 2 * 1024 * 1024) http else SourceHttp(
            timeoutMs = if (maxBytes > LARGE_FETCH_BYTES) LARGE_FETCH_TIMEOUT_MS else 35_000,
            maxBytes = maxBytes,
        )
        transport.get(url, url)
    }

    /** 大书源包先落到临时文件，再流式解析，避免下载和解析各留一份完整副本。 */
    suspend fun fetchSourceDraft(url: String): SourceDraft = runInterruptible(Dispatchers.IO) {
        val clean = url.trim()
        if (RuleEngine.origin(clean) == null) error("地址必须是 HTTP(S)，不能带账号。")
        val file = File.createTempFile("source-import-", ".json", root)
        try {
            SourceHttp(timeoutMs = LARGE_FETCH_TIMEOUT_MS, maxBytes = SourceImport.MAX_BYTES)
                .download(clean, clean, file)
            SourceImport.parse(file)
        } finally {
            file.delete()
        }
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

    /** 发现分类的请求地址只能配合打开时的规则使用，不能在书源被改写后复用旧地址。 */
    suspend fun explore(expected: BookSource, pageUrl: String): List<SearchHit> {
        val source = _state.value.file.sources.find {
            it.url == expected.url && it.enabled && it.enabledExplore && it.exploreUrl.isNotBlank() &&
                it.exploreUrl == expected.exploreUrl && it.rawJson == expected.rawJson
        } ?: error("发现分类已变更或停用，请重新选择。")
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

    private fun nextId(prefix: String): String {
        sequence += 1
        return "$prefix-${clock()}-$sequence"
    }
}

/**
 * 保存收敛后的段落与 UTF-16 字符锚点及章内进度比例；
 * 当已标完读的书向后翻到新章节（`chapterIndex > this.chapterIndex`）时撤销 `finished`，
 * 以便历史遗留或跨源后新增章节的书继续阅读时自动恢复正常进度；停留或回翻旧章保留完读状态。
 */
internal fun Book.withSavedPosition(
    chapterIndex: Int,
    paragraphIndex: Int,
    characterOffset: Int,
    body: List<String>,
    now: Long,
): Book {
    val paragraph = paragraphIndex.coerceIn(0, body.lastIndex.coerceAtLeast(0))
    val character = safeOffset(body.getOrNull(paragraph).orEmpty(), characterOffset)
    val fraction = if (localChapterLengths.isNotEmpty()) body.localFraction(paragraph, character)
        else paragraphFraction(body, paragraph, character)
    return copy(
        chapterIndex = chapterIndex,
        paragraphIndex = paragraph,
        characterOffset = character,
        chapterFraction = fraction,
        lastOpenedAt = now,
        finished = finished && chapterIndex <= this.chapterIndex,
    )
}

private fun safeOffset(text: String, offset: Int): Int {
    val limit = offset.coerceIn(0, text.length)
    return if (limit in 1 until text.length && text[limit].isLowSurrogate() && text[limit - 1].isHighSurrogate()) limit - 1 else limit
}

private fun paragraphFraction(body: List<String>, paragraph: Int, character: Int): Float {
    val size = body.sumOf { it.length }.coerceAtLeast(1)
    return ((body.take(paragraph).sumOf { it.length } + character).toFloat() / size).coerceIn(0f, 1f)
}
