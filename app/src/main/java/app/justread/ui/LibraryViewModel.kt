package app.justread.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.justread.JustReadApplication
import app.justread.data.BackupCodec
import app.justread.data.BackupPayload
import app.justread.data.SearchPage
import app.justread.data.SearchProgress
import app.justread.data.SourceCandidateCache
import app.justread.data.pendingShelfCoverUrl
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ReaderSettings
import app.justread.importing.BookImportBatch
import app.justread.importing.documentInfo
import app.justread.importing.stageBookImport
import app.justread.reader.ChapterCache
import app.justread.reader.PrefetchFailures
import app.justread.reader.sameChapter
import app.justread.source.SearchHit
import app.justread.source.SourceImport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** 预览与成功回执由同一个状态持有，确认过程中重建页面也不会丢失结果。 */
internal sealed interface BookImportState {
    data object Idle : BookImportState
    data class Preview(val batch: BookImportBatch, val saving: Boolean = false) : BookImportState
    data class Done(val added: Int) : BookImportState
}

sealed interface BackupState {
    data object Idle : BackupState
    data object Reading : BackupState
    data object Restoring : BackupState
    data class Preview(val payload: BackupPayload) : BackupState
    data class Done(val added: Int) : BackupState
    data class Failed(val reason: String) : BackupState
}

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as JustReadApplication).repository
    val library = repository.state

    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    internal var bookImport by mutableStateOf<BookImportState>(BookImportState.Idle)
        private set
    var stagedSources by mutableStateOf<List<BookSource>?>(null)
    var sourceInputError by mutableStateOf<String?>(null)
        private set
    var skippedSources by androidx.compose.runtime.mutableIntStateOf(0)
    var skippedReasons by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    var hits by mutableStateOf<List<SearchHit>>(emptyList())
    var backupState by mutableStateOf<BackupState>(BackupState.Idle)
        private set
    private var backupStage: Job? = null
    private var importStage: Job? = null
    private var sourceStage: Job? = null
    private var searchJob: Job? = null
    private var loadJob: Job? = null
    private var activeWorks = 0
    private val prefetchJobs = mutableMapOf<String, Job>()
    private val prefetchLoads = mutableMapOf<String, Deferred<Boolean>>()
    private val prefetchFailures = PrefetchFailures()
    private val shelfCoverRequests = Semaphore(3)
    private val positions = Channel<PositionUpdate>(Channel.UNLIMITED)
    private val mediaPositions = Channel<Pair<String, Int>>(Channel.UNLIMITED)
    var searchPending by mutableStateOf(false)
        private set
    var searchProgress by mutableStateOf<SearchProgress?>(null)
        private set
    var activeQuery by mutableStateOf("")
        private set
    var searchPage by androidx.compose.runtime.mutableIntStateOf(1)
        private set
    private var searchScope: Set<String> = emptySet()
    private var currentPage: SearchPage? = null
    var searchPaused by mutableStateOf(false)
        private set

    /** 进度从播放器和阅读器退出时也可能送达，保持写入顺序，避免旧页覆盖新页。 */
    internal fun saveMediaPosition(key: String, position: Int) {
        mediaPositions.trySend(key to position)
    }

    init {
        retryLibrary()
        viewModelScope.launch {
            for ((key, position) in mediaPositions) {
                try {
                    repository.saveMediaPosition(key, position)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    message = "媒体进度未能保存。"
                }
            }
        }
        viewModelScope.launch {
            for (position in positions) {
                try {
                    repository.savePosition(position.id, position.chapter, position.paragraph, position.offset, position.chapterId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    message = "未能保存阅读位置。"
                }
            }
        }
    }

    fun retryLibrary() {
        if (loadJob?.isActive == true) return
        repository.markLoadFailed(null)
        loadJob = viewModelScope.launch {
            try {
                repository.load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                repository.markLoadFailed(error.message ?: "暂时无法打开本地书库。")
                return@launch
            }
            work { repository.runDueChecks() }
        }
    }

    fun clearMessage() {
        message = null
    }

    internal fun saveRule(rule: app.justread.domain.TextRule, done: () -> Unit = {}) = work {
        repository.saveTextRule(rule)
        done()
    }

    internal fun moveRule(id: String, step: Int) = work { repository.shiftTextRule(id, step) }

    internal suspend fun addRules(rules: List<app.justread.domain.TextRule>) = repository.addTextRules(rules)

    fun deleteTextRule(id: String) = work { repository.deleteTextRule(id) }

    fun saveWebDav(endpoint: String) = work {
        repository.saveWebDav(endpoint)
        message = if (endpoint.isBlank()) "已清除本机地址。" else "地址已保存到本机，不会连接服务器。"
    }

    fun setWebDavAutomatic(enabled: Boolean) = work {
        repository.setWebDavAutomatic(enabled)
        message = "只记住了这个偏好，没有开始上传。"
    }

    fun saveRss(url: String, name: String) = work {
        repository.saveRss(
            app.justread.domain.RssSource(url = url.trim(), name = name.trim().ifBlank { url.trim() }),
        )
        message = "订阅已保存在本机。"
    }

    fun saveRssJson(text: String) = work { saveRssFromText(text) }

    fun deleteRss(url: String) = work { repository.deleteRss(url) }

    var debugText by mutableStateOf<String?>(null)
    var debugLog by mutableStateOf<List<String>>(emptyList())
    private var explorePage by mutableStateOf(ExplorePage())
    val exploreHits get() = explorePage.hits
    internal val explorePageNumber get() = explorePage.number

    fun saveSubscription(name: String, url: String, type: Int) = work {
        repository.saveSubscription(name, url, type)
        message = "订阅定义已保存在本机，不会自动更新。"
    }

    fun deleteSubscription(id: Long) = work { repository.deleteSubscription(id) }

    fun deleteSubscriptions(items: List<app.justread.domain.SubscriptionDef>) = work {
        val count = repository.deleteSubscriptions(items)
        message = "已删除 $count 条订阅定义，导入的内容仍保留。"
    }

    internal fun fetchSubscription(id: Long, onPrepared: (app.justread.rss.SubscriptionPreview) -> Unit) = launchWork {
        val def = library.value.file.subscriptions.find { it.id == id } ?: error("找不到这条订阅。")
        check(def.type in 0..3 && app.justread.rss.SubscriptionDefinitions.urlKey(def.url) != null) { "订阅定义无效。" }
        val limit = if (def.type == 0 || def.type == 3) SourceImport.SUBSCRIPTION_MAX_BYTES else app.justread.rss.SubscriptionPreview.MAX_BYTES
        val text = repository.fetchText(def.url, limit)
        val preview = withContext(Dispatchers.Default) { app.justread.rss.SubscriptionPreview.parse(def.type, text) }
        if (def !in library.value.file.subscriptions) error("订阅定义已变化，请重试。")
        if (preview is app.justread.rss.SubscriptionPreview.Books) {
            cancelSources()
            stagedSources = preview.draft.sources
            skippedSources = preview.draft.skipped
            skippedReasons = preview.draft.reasons
        }
        onPrepared(preview)
    }

    internal suspend fun commitSubscription(
        preview: app.justread.rss.SubscriptionPreview.Batch,
        from: app.justread.domain.SubscriptionDef?,
    ) {
        if (from != null && from !in library.value.file.subscriptions) error("订阅定义已变化，请重新获取。")
        message = when (preview) {
            is app.justread.rss.SubscriptionPreview.Definitions -> {
                repository.importSubscriptions(preview.definitions)
                "已保存 ${preview.definitions.size} 条订阅定义。"
            }
            is app.justread.rss.SubscriptionPreview.Feeds -> {
                repository.saveRssBatch(preview.sources)
                "已保存 ${preview.sources.size} 个订阅源。"
            }
            is app.justread.rss.SubscriptionPreview.Rules -> {
                val rules = preview.entries.map { it.original.toMutableMap().apply {
                    put("isRegex", kotlinx.serialization.json.JsonPrimitive(false))
                } }.map { kotlinx.serialization.json.JsonObject(it) }
                val accepted = app.justread.data.parseReplacementRules(kotlinx.serialization.json.JsonArray(rules).toString(), false)
                check(accepted.size == preview.entries.size) { "所选规则已失效，请重新预览。" }
                repository.addTextRules(accepted)
                "已导入 ${accepted.size} 条字面替换规则。"
            }
        }
    }

    private suspend fun saveRssFromText(text: String) {
        val rows = withContext(Dispatchers.Default) { app.justread.rss.FeedDefinitions.parse(text) }
        repository.saveRssBatch(rows)
        message = "已保存 ${rows.size} 个订阅源。"
    }

    fun updateContentRule(url: String, contentRule: String) = work {
        repository.updateContentRule(url, contentRule)
        message = "正文规则已保存。"
    }

    fun updateSource(url: String, name: String, group: String, searchUrl: String, exploreUrl: String, comment: String) = work {
        repository.updateSource(url, name, group, searchUrl, exploreUrl, comment)
        message = "书源已更新。"
    }

    private data class ExploreRequest(val source: BookSource, val template: String, val page: Int = 1)
    private var currentExplore by mutableStateOf<ExploreRequest?>(null)
    private var exploreJob: Job? = null

    init {
        viewModelScope.launch {
            library.collect { snapshot ->
                val request = currentExplore ?: return@collect
                if (!request.source.canReuseExplore(snapshot.file.sources)) closeExplore()
            }
        }
    }

    internal val hasExploreSession get() = currentExplore != null
    internal val explorePaged get() = currentExplore?.template?.contains("{{page}}") == true
    val exploreHasNext get() = explorePaged && explorePage.more && explorePage.number < 9999

    /** 首次结果为空也保留操作栏，便于刷新或跳过空的第一页。 */
    fun openExplore(source: BookSource, pageUrl: String) {
        closeExplore()
        if (!source.canReuseExplore(library.value.file.sources)) return
        val request = ExploreRequest(source, pageUrl)
        currentExplore = request
        requestExplore(request)
    }

    fun nextExplore() {
        val request = currentExplore ?: return
        if (exploreHasNext) requestExplore(request.copy(page = request.page + 1), append = true)
    }

    /** 主动刷新或跳页不混入已追加的旧结果，不对固定地址开放页码输入。 */
    internal fun goToExplorePage(page: Int) {
        val request = currentExplore ?: return
        if (page !in 1..9999 || (!explorePaged && page != 1)) return
        requestExplore(request.copy(page = page))
    }

    fun closeExplore() {
        exploreJob?.cancel()
        explorePage = ExplorePage()
        currentExplore = null
    }

    private fun requestExplore(request: ExploreRequest, append: Boolean = false) {
        exploreJob?.cancel()
        if (!request.source.canReuseExplore(library.value.file.sources)) {
            closeExplore()
            return
        }
        exploreJob = launchWork {
            val target = request.template.replace("{{page}}", request.page.toString())
            val result = repository.explore(request.source, target)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!request.source.canReuseExplore(library.value.file.sources)) {
                closeExplore()
                return@launchWork
            }
            val updated = explorePage.receive(request.page, result, append)
            when {
                append && !updated.more -> message = "没有更多结果。"
                result.isEmpty() -> message = "这一页没有解析出书目。"
                else -> currentExplore = request
            }
            explorePage = updated
        }
    }

    fun debugSource(url: String) = work {
        val source = library.value.file.sources.find { it.url == url } ?: error("书源不在本机。")
        debugText = null
        val started = System.currentTimeMillis()
        val line = withContext(Dispatchers.IO) {
            val template = app.justread.source.RuleEngine.searchTargets(source.searchUrl).firstOrNull()
                ?: error("此书源没有搜索地址。")
            val request = app.justread.source.RuleEngine.planRequest(source.url, source.rawJson, template, mapOf("key" to "的", "page" to "1"))
            val response = app.justread.source.SourceHttp().execute(request, source.url)
            val elapsed = System.currentTimeMillis() - started
            "${request.method} ${response.finalUrl.substringBefore('?')} · HTTP ${response.status} · ${elapsed}ms · ${response.text.length} 字\n${response.text.take(800)}"
        }
        debugText = line
        debugLog = (listOf(line) + debugLog).take(8)
    }

    fun updateSourceRules(url: String, bookList: String, chapterList: String, content: String) = work {
        repository.updateSourceRules(url, bookList, chapterList, content)
        message = "规则已保存。"
    }

    fun updateRuleField(url: String, section: String, field: String, value: String) = work {
        repository.updateRuleField(url, section, field, value)
        message = "规则已保存。"
    }

    fun updateSubscription(id: Long, name: String, url: String, type: Int) = work {
        repository.updateSubscription(id, name, url, type)
        message = "订阅定义已更新。"
    }

    fun moveSubscription(id: Long, up: Boolean) = work { repository.moveSubscription(id, up) }

    fun updateCheckPlan(enabled: Boolean, hours: Int, retry: Boolean) = work {
        val current = library.value.file.checkPlan
        repository.updateCheckPlan(current.copy(enabled = enabled, intervalHours = hours, retryTransient = retry))
        message = if (enabled) "应用打开时会按间隔检查已启用的书源。" else "已关闭定时校验。"
    }

    internal fun addMark(target: app.justread.data.MarkTarget, color: String, note: String, onSaved: () -> Unit) = work {
        repository.addMark(target, color, note)
        message = "标注已留在本机。"
        onSaved()
    }

    fun deleteMark(mark: app.justread.domain.ReaderMark, undo: Boolean = false, onDone: () -> Unit) = work {
        repository.deleteMark(mark, undo)
        onDone()
    }

    internal suspend fun clearCached(book: Book, reading: Int, indexes: Set<Int>): Int {
        prefetchJobs.remove(book.id)?.cancel()
        return repository.clearCachedChapters(book, reading, indexes)
    }

    internal suspend fun cacheAhead(
        book: Book, start: Int, count: Int, stopped: () -> Boolean,
        report: (app.justread.reader.CacheProgress) -> Unit,
    ) {
        stopPrefetch(book.id)
        val sources = library.value.file.sources
        ChapterCache.download(book, start, count, { library.value.file }, repository::wifiConnected, stopped, report) { index ->
            val sourceId = book.chapters[index].sourceOf(book)
            val source = sources.firstOrNull { it.url == sourceId && it.enabled }
            source != null && repository.cacheChapter(book, index, source).isNotEmpty()
        }
    }

    internal val sourceChanges = SourceChangeSession(repository, viewModelScope, SourceCandidateCache {
        File(checkNotNull(app.cacheDir), "source-candidates-v1")
    })
    internal fun saveChangeSettings(value: app.justread.domain.ChangeSourceSettings) = work { repository.setChangeSettings(value) }

    /** 停止旧版预取，再按调用方选择的确认方式交由仓库换源。 */
    internal suspend fun applyChange(
        plan: app.justread.data.SourceChange, picked: app.justread.data.Candidate, mode: String,
        options: app.justread.domain.ChangeSourceSettings, confirm: app.justread.data.ConfirmChapter,
        compare: app.justread.data.ConfirmChapterComparison? = null,
        refreshCatalog: Boolean = false,
    ): app.justread.data.ChangeResult? {
        prefetchJobs.remove(plan.book.id)?.cancel()
        prefetchFailures.reset(plan.book.id)
        val target = if (refreshCatalog) repository.reloadSourceCandidate(plan.book, picked, options.checkAuthor) else picked
        return repository.applyChange(plan.book, target, mode, options, confirm, compare).also { changed ->
            // 已有有效本地封面时 pendingShelfCoverUrl 为 null，fetchShelfCover 会直接返回。
            if (mode == "book" || mode == "copy") changed?.book?.let(::fetchShelfCover)
        }
    }

    fun switchSource(bookId: String, hit: SearchHit, mode: String, confirm: app.justread.data.ConfirmChapter, onDone: (Book) -> Unit) = work {
        prefetchJobs.remove(bookId)?.cancel()
        prefetchFailures.reset(bookId)
        val book = repository.switchSource(bookId, hit, mode, confirm) ?: return@work
        if (mode == "book" || mode == "copy") fetchShelfCover(book)
        onDone(book)
        message = when (mode) {
            "chapter" -> "已更新本章正文。"
            "copy" -> "已另存《${book.title}》。"
            else -> "已更换《${book.title}》的书源。"
        }
    }

    internal fun setSourceListSort(sort: String) = work { repository.setSourceListSort(sort) }

    internal fun groupSourcesByDomain(enabled: Boolean) = work { repository.groupSourcesByDomain(enabled) }

    internal fun moveSource(url: String, move: app.justread.data.SourceMove, anchor: String?) = work {
        repository.moveSource(url, move, anchor)
    }

    internal suspend fun changeSources(selected: List<BookSource>, change: app.justread.data.SourceListChange): Int =
        repository.changeSources(selected, change)

    internal data class CheckProgress(val scope: String, val done: Int, val total: Int, val cancelling: Boolean = false)

    private var manualChecks: Job? = null
    internal var checkProgress by mutableStateOf<CheckProgress?>(null)
        private set

    internal fun checkSources(selected: List<BookSource>, scope: String) {
        if (checkProgress != null) return
        val targets = selected.filter { it.enabled }.distinctBy { it.url }
        if (targets.isEmpty()) return
        val start = CheckProgress(scope, 0, targets.size)
        checkProgress = start
        manualChecks = launchWork {
            try {
                val count = repository.checkSources(targets) { done -> checkProgress = start.copy(done = done) }
                message = "已检测 $count 个书源。" + if (count < targets.size) "已跳过配置有变化的书源。" else ""
            } catch (cancelled: CancellationException) {
                message = "已取消书源检测。"
                throw cancelled
            } finally {
                checkProgress = null
            }
        }
    }

    internal fun cancelSourceChecks() {
        val progress = checkProgress ?: return
        checkProgress = progress.copy(cancelling = true)
        manualChecks?.cancel()
    }

    fun checkSources(url: String?) = work {
        val count = repository.checkSources(url?.let { setOf(it) })
        message = if (count == 0) "没有可检查的书源。" else "已检查 $count 条书源。"
    }

    suspend fun openFeed(source: app.justread.domain.RssSource, page: Int): app.justread.rss.RssPage {
        val template = source.sortUrl.lineSequence().firstOrNull { it.isNotBlank() }?.substringAfter("::", source.url) ?: source.url
        val url = app.justread.rss.RssFeedParser.pageUrl(template, page, source.url) ?: source.url
        return repository.loadRss(source, url)
    }

    suspend fun openArticle(source: app.justread.domain.RssSource, url: String) = repository.loadArticle(source, url)

    /** 昵称仅保存到当前书库，不连接账号服务。 */
    fun setProfileName(name: String) = work { repository.setProfileName(name) }

    /** 新选择覆盖旧预览。元数据查询、正文解析和字数统计都在后台完成。 */
    fun stageImport(uris: List<Uri>) {
        if (uris.isEmpty()) return
        cancelImport()
        importStage = launchWork {
            val batch = withContext(Dispatchers.IO) {
                stageBookImport(uris, info = { uri ->
                    ensureActive()
                    documentInfo(getApplication(), uri)
                }) { uri, limit ->
                    ensureActive()
                    readUri(uri, limit)
                }
            }
            bookImport = BookImportState.Preview(batch)
        }
    }

    /** 只提交已预览的成功项；写入失败保留这一批，成功后通知页面实际新增数量。 */
    fun confirmImport() {
        val pending = bookImport as? BookImportState.Preview ?: return
        if (busy || pending.saving || pending.batch.previews.isEmpty()) return
        val saving = pending.copy(saving = true)
        bookImport = saving
        work {
            try {
                val added = repository.addImported(pending.batch.previews.map { it.imported })
                if (bookImport === saving) bookImport = BookImportState.Done(added)
            } finally {
                if (bookImport === saving) bookImport = pending
            }
        }
    }

    /** 真正返回时取消仍在解析的批次。已确认的写入继续完成，但不向下次打开的页面回填回执。 */
    internal fun leaveImport() {
        val preview = bookImport as? BookImportState.Preview
        if (preview == null || preview.saving || preview.batch.previews.isEmpty()) cancelImport()
    }

    /** 清除本次预览或回执，不改变已保存的书籍。 */
    fun cancelImport() {
        importStage?.cancel()
        bookImport = BookImportState.Idle
    }

    fun removeBook(id: String) = work { repository.removeBook(id) }
    fun removeBooks(ids: List<String>) = work { repository.removeBooks(ids) }
    /** 恢复在架状态后才补取封面，不把封面网络错误当成恢复失败。 */
    fun restoreShelf(ids: List<String>) = work {
        val offShelf = library.value.file.books.filter { it.id in ids && !it.inShelf }.mapTo(hashSetOf()) { it.id }
        repository.restoreShelf(ids)
        library.value.file.books.filter { it.id in offShelf }.forEach(::fetchShelfCover)
    }
    fun setPinned(ids: List<String>, pinned: Boolean) = work { repository.setPinned(ids, pinned) }

    fun setFinished(id: String, finished: Boolean) = work { repository.setFinished(id, finished) }
    fun finishBooks(ids: List<String>) = work { repository.finishBooks(ids.toSet()) }

    fun savePosition(id: String, chapter: Int, paragraph: Int, characterOffset: Int = 0) {
        val chapterId = library.value.file.books.firstOrNull { it.id == id }?.chapters?.getOrNull(chapter)?.id ?: return
        positions.trySend(PositionUpdate(id, chapter, paragraph, characterOffset, chapterId))
    }

    suspend fun paragraphs(bookId: String, chapterId: String) = repository.paragraphs(bookId, chapterId)

    suspend fun ensureChapter(bookId: String, index: Int): List<String> {
        val chapterId = chapterId(bookId, index)
        val body = repository.ensureChapter(bookId, index, true)
        chapterId?.let { prefetchFailures.success(bookId, it) }
        return body
    }

    suspend fun refreshChapter(bookId: String, index: Int): List<String> {
        val chapterId = chapterId(bookId, index)
        val body = repository.refreshChapter(bookId, index)
        chapterId?.let { prefetchFailures.success(bookId, it) }
        return body
    }

    private fun chapterId(bookId: String, index: Int): String? =
        library.value.file.books.firstOrNull { it.id == bookId }?.chapters?.getOrNull(index)?.id

    internal fun stopPrefetch(bookId: String) {
        prefetchJobs.remove(bookId)?.cancel()
    }

    /** 等上一轮已发出的下载结束，只在原目录上预读附近最多十个位置。 */
    internal fun prefetch(bookId: String, index: Int) {
        stopPrefetch(bookId)
        val file = library.value.file
        val book = file.books.find { it.id == bookId } ?: return
        if (!ChapterCache.available(book) || index !in book.chapters.indices || file.sources.none { it.url == book.sourceId && it.enabled }) return
        val neighbors = buildList {
            add(index + 1)
            add(index - 1)
            for (step in 2..10) add(index + step)
            for (step in 2..10) add(index - step)
        }.filter { it in book.chapters.indices }.take(10)
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                prefetchLoads[bookId]?.join()
                for (target in neighbors) {
                    val latest = library.value.file.books.find { it.id == bookId }
                    if (!book.sameChapter(latest, target) || latest?.chapters?.size != book.chapters.size) break
                    val chapter = latest.chapters[target]
                    if (chapter.cached || chapter.volume || chapter.locked || chapter.url.isNullOrBlank()) continue
                    if (!prefetchFailures.shouldTry(bookId, chapter.id)) continue
                    val source = file.sources.firstOrNull { it.url == chapter.sourceOf(book) && it.enabled } ?: continue
                    if (!prefetchChapter(book, target, source)) break
                }
            } finally {
                if (prefetchJobs[bookId] === coroutineContext[Job]) prefetchJobs.remove(bookId)
            }
        }
        prefetchJobs[bookId] = job
        job.start()
    }

    /** 让正在下载的章节正常落盘，前台打开同一章会等同一个章节锁。 */
    private suspend fun prefetchChapter(book: Book, index: Int, source: BookSource): Boolean {
        val chapterId = book.chapters[index].id
        val pending = viewModelScope.async(start = CoroutineStart.LAZY) {
            try {
                val saved = repository.cacheChapter(book, index, source).isNotEmpty()
                if (saved) prefetchFailures.success(book.id, chapterId)
                saved
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                prefetchFailures.failure(book.id, chapterId)
                true
            } finally {
                prefetchLoads.remove(book.id)
            }
        }
        prefetchLoads[book.id] = pending
        return pending.await()
    }

    fun bookmark(bookId: String, chapter: Int, paragraph: Int, quote: String, characterOffset: Int = 0) = work {
        repository.addNote(bookId, chapter, paragraph, quote, "", characterOffset)
        message = "已收藏这段。"
    }

    fun addThought(bookId: String, chapter: Int, paragraph: Int, quote: String, body: String,
                   characterOffset: Int = 0, draftKey: String? = null, onSaved: () -> Unit = {}) = work {
        if (body.isBlank()) error("先写下一句想法。")
        repository.addNote(bookId, chapter, paragraph, quote, body.trim(), characterOffset, draftKey)
        message = "想法已留在本机。"
        onSaved()
    }

    fun updateNote(id: String, body: String, onSaved: () -> Unit) = work {
        repository.updateNote(id, body)
        onSaved()
    }

    fun saveNoteDraft(key: String, body: String) = work { repository.saveNoteDraft(key, body) }

    /** 在原有本机归档目录之间切换，保留阅读器中的章节确认流程。 */
    fun switchArchive(bookId: String, variantId: String, confirm: app.justread.data.ConfirmChapter, onDone: (Book) -> Unit) = work {
        prefetchJobs.remove(bookId)?.cancel()
        prefetchFailures.reset(bookId)
        val book = repository.switchArchive(bookId, variantId, confirm) ?: return@work
        onDone(book)
        message = "已切换归档来源。"
    }

    fun deleteNote(id: String) = work { repository.deleteNote(id) }
    fun restoreNotes(items: List<app.justread.domain.Note>) = work { repository.restoreNotes(items) }
    // 确保用户在阅读后立即清空时，先前排队的末次结算不能重新生成今天的足迹。
    private val historyWrites = Mutex()
    fun deleteHistory(ids: Set<String>) = work { historyWrites.withLock { repository.deleteHistory(ids) } }
    suspend fun loadFeedUrl(source: app.justread.domain.RssSource, url: String) = repository.loadRss(source, url)

    fun updateSettings(settings: ReaderSettings) = work { repository.updateSettings(settings) }

    fun setGrid(grid: Boolean) = work { repository.setShelfGrid(grid) }

    /** 保留布局模式，只修改网格密度。 */
    fun setShelfColumns(count: Int) = work { repository.setShelfColumns(count) }

    /** 只有备注已写入书库时才关闭编辑器。 */
    fun saveBookRemark(id: String, remark: String, onSaved: () -> Unit) = work {
        repository.saveBookRemark(id, remark)
        onSaved()
    }
    /** 在跟随系统、白天、夜晚之间切换外观，不改写手选纸色。 */
    fun setAppearance(mode: String) = work { repository.setAppearance(mode) }
    fun setShelfFilter(filter: String) = work { repository.setShelfFilter(filter) }
    fun setShelfSort(sort: String) = work { repository.setShelfSort(sort) }
    fun clearSearchHistory() = work { repository.clearSearchHistory() }

    fun savePreset(name: String) = work { repository.savePreset(name) }

    fun deletePreset(id: String) = work { repository.deletePreset(id) }

    fun applyPreset(id: String) = work { repository.applyPreset(id) }

    internal fun moveBooks(ids: Set<String>, target: String?) = work { repository.moveBooks(ids, target) }
    internal fun shiftGroup(id: String, step: Int) = work { repository.shiftGroup(id, step) }

    fun createGroup(name: String) = work { repository.createGroup(name) }

    /** 书架“新建并选中”需要拿到落盘后的分组 ID；失败把原因交回弹层就地显示。 */
    fun createGroup(name: String, onResult: (String?, String?) -> Unit) = launchWork {
        try {
            onResult(repository.createGroup(name), null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            onResult(null, failure.message ?: "无法创建分组。")
        }
    }

    fun renameGroup(id: String, name: String) = work { repository.renameGroup(id, name) }

    fun deleteGroup(id: String) = work { repository.deleteGroup(id) }

    fun toggleGroup(bookId: String, groupId: String) = work { repository.toggleGroup(bookId, groupId) }

    fun stageSources(text: String) = stageSourceInput { SourceImport.parse(text) }

    fun stageSourceFile(uri: Uri) = stageSourceInput {
        val input = getApplication<Application>().contentResolver.openInputStream(uri)
            ?: error("无法读取书源文件。")
        input.use { SourceImport.parse(it) }
    }

    fun stageSourceUrl(url: String) = stageSourceInput { repository.fetchSourceDraft(url.trim()) }

    private fun stageSourceInput(read: suspend () -> app.justread.source.SourceDraft) {
        cancelSources()
        sourceStage = launchWork {
            try {
                val draft = withContext(Dispatchers.IO) { read() }
                stagedSources = draft.sources
                skippedSources = draft.skipped
                skippedReasons = draft.reasons
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // A snackbar behind a modal sheet is not visible. Keep the reason with its input.
                sourceInputError = when (failure) {
                    is app.justread.source.SourceTransportException -> "${failure.message}可重试，或选择已下载的 JSON 文件。"
                    is IllegalStateException -> failure.message ?: "书源内容无效。"
                    else -> "无法读取书源，请重新选择文件或检查链接。"
                }
            }
        }
    }

    fun confirmSources(selected: Set<String>) = work {
        val chosen = stagedSources.orEmpty().filter { it.url in selected }.distinctBy { it.url }
        if (chosen.isEmpty()) error("先选择要保存的书源。")
        repository.replaceSources(chosen)
        stagedSources = null
        skippedSources = 0
        message = "已处理 ${chosen.size} 条书源配置。"
    }

    fun cancelSources() {
        sourceStage?.cancel()
        sourceInputError = null
        skippedReasons = emptyMap()
        stagedSources = null
        skippedSources = 0
    }

    fun deleteSource(url: String) = work { repository.deleteSource(url) }
    suspend fun deleteSources(urls: Set<String>) = repository.deleteSources(urls)
    suspend fun undoSourceChange(items: List<BookSource>, deleted: Boolean): Int = repository.undoSourceChange(items, deleted)
    fun setSourceEnabled(url: String, enabled: Boolean) = work { repository.setSourceEnabled(url, enabled) }
    suspend fun setSourcesEnabled(urls: Set<String>, enabled: Boolean) = repository.setSourcesEnabled(urls, enabled)

    /** 提交新搜索或在同一范围追加一页。显式空集合表示只搜本地，绝不扩大到全部书源。 */
    fun searchSources(keyword: String, scope: Set<String>? = null, append: Boolean = false) {
        val query = keyword.trim().take(160)
        if (query.isEmpty()) return
        val available = searchableUrls()
        val targets = scope?.intersect(available) ?: available
        val nextPage = append && activeQuery == query && searchScope == targets
        stopWorkers()
        searchPage = if (nextPage) searchPage + 1 else 1
        if (!nextPage) {
            hits = emptyList()
            viewModelScope.launch {
                try { repository.rememberSearch(query) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { message = "未能保存搜索记录。" }
            }
        }
        activeQuery = query
        searchScope = targets
        val page = SearchPage(targets, hits)
        currentPage = page
        dispatchRemaining(page)
    }

    private fun searchableUrls() = library.value.file.sources.asSequence()
        .filter { it.enabled && it.searchUrl.isNotBlank() }.map { it.url }.toSet()

    private fun dispatchRemaining(page: SearchPage) {
        searchPaused = false
        searchProgress = page.progress
        val remaining = page.remaining
        if (remaining.isEmpty()) return
        searchPending = true
        searchJob = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val owner = coroutineContext[Job]
            try {
                repository.search(activeQuery, searchPage, remaining) { url, result ->
                    // 网络栈可能在停止后才返回。即使关键词相同，旧任务也不能写进新结果。
                    if (searchJob === owner) {
                        page.record(url, result, android.os.SystemClock.elapsedRealtime())?.let { hits = it }
                        searchProgress = page.progress
                    }
                }
                if (searchJob === owner && searchPage > 1 && page.completedWithoutNewHits) message = "没有更多结果。"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (searchJob === owner) message = failure.message ?: "搜索失败。"
            } finally {
                if (searchJob === owner) {
                    page.flush()?.let { hits = it }
                    searchPending = false
                    searchJob = null
                }
            }
        }
        searchJob?.start()
    }

    private fun stopWorkers() {
        val previous = searchJob
        searchJob = null
        searchPending = false
        previous?.cancel()
    }

    /** 暂停保留进度和已完成来源，包括没有命中的来源。 */
    fun pauseSearch() {
        if (!searchPending) return
        stopWorkers()
        currentPage?.flush()?.let { hits = it }
        searchPaused = currentPage?.remaining?.isNotEmpty() == true
    }

    /** 在原页继续，忽略暂停期间停用或移除的书源。 */
    fun resumeSearch() {
        val page = currentPage ?: return
        if (!searchPaused) return
        page.restrictTo(searchableUrls())
        dispatchRemaining(page)
    }

    /** 离开或清空时放弃本轮搜索，不允许下次进入恢复过期任务。 */
    fun cancelSearch() {
        stopWorkers()
        currentPage = null
        activeQuery = ""
        searchScope = emptySet()
        searchPaused = false
        searchProgress = null
        hits = emptyList()
    }

    /** 删除一条历史记录，不改动其他关键词。 */
    fun removeSearchHistory(keyword: String) = work { repository.removeSearchHistory(keyword) }

    internal suspend fun previewRemote(hit: SearchHit): Book = repository.preview(hit)
    /** 先完成入架，详情页或阅读器不等待封面下载。 */
    internal suspend fun addRemote(book: Book): Book {
        val (saved, added) = repository.addPreview(book)
        if (added) fetchShelfCover(saved)
        return saved
    }

    private fun fetchShelfCover(book: Book) {
        if (book.pendingShelfCoverUrl() == null) return
        viewModelScope.launch {
            shelfCoverRequests.withPermit {
                try {
                    repository.fetchShelfCover(book)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // 封面是可选内容，失败时继续使用现有的排版封面，不打断阅读。
                }
            }
        }
    }
    internal fun refreshCover(book: Book) = work {
        repository.refreshCover(book)
        message = "封面已刷新。"
    }

    /** 足迹写入失败不能阻断已载入的正文；时长只可绑定成功写入的记录。 */
    internal fun record(book: Book, chapter: Int, type: String): Deferred<String?> = viewModelScope.async {
        try {
            repository.record(book, chapter, type)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = "本次阅读记录未能保存。"
            null
        }
    }

    /** 离开阅读页后仍可完成最后一个时段的保存，不能阻塞页面退出。 */
    internal fun addReadingTime(visit: Deferred<String?>, elapsed: Long) {
        if (elapsed <= 0) return
        val endAt = System.currentTimeMillis()
        viewModelScope.launch {
            try {
                historyWrites.withLock {
                    val id = visit.await() ?: return@withLock
                    repository.addReadingTime(id, endAt, elapsed)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = "本次阅读时长未能保存。"
            }
        }
    }

    /** 以打开查询时的净化设置搜索，仅访问已缓存正文，结果内含显示文本偏移。 */
    internal suspend fun searchInBook(book: Book, query: String): BookSearchResult = withContext(Dispatchers.Default) {
        searchSavedText(library.value.file, book, query) { repository.paragraphs(book.id, it) }
    }

    fun exportBackup(password: CharArray?): ByteArray = repository.exportBackup(password)

    fun stageBackup(uri: Uri, password: CharArray?) {
        if (backupState == BackupState.Restoring) return
        cancelBackup()
        backupState = BackupState.Reading
        backupStage = viewModelScope.launch {
            try {
                val payload = withContext(Dispatchers.IO) {
                    BackupCodec.decode(readUri(uri, BackupCodec.MAX_FILE_BYTES), password)
                }
                backupState = BackupState.Preview(payload)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                backupState = BackupState.Failed(if (failure is IllegalStateException) failure.message ?: "备份无效。" else "无法读取所选文件。")
            } finally {
                password?.fill('\u0000')
            }
        }
    }

    fun confirmBackup(includeSettings: Boolean) {
        val payload = (backupState as? BackupState.Preview)?.payload ?: return
        backupState = BackupState.Restoring
        backupStage = viewModelScope.launch {
            try {
                backupState = BackupState.Done(repository.restore(payload, includeSettings))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                backupState = BackupState.Failed("恢复未完成，请检查文件内容和可用空间。")
            }
        }
    }

    fun cancelBackup() {
        if (backupState == BackupState.Restoring) return
        backupStage?.cancel()
        backupState = BackupState.Idle
    }

    private fun readUri(uri: Uri, limit: Int): ByteArray {
        return getApplication<Application>().contentResolver.openInputStream(uri)?.use { readBounded(it, limit) }
            ?: error("无法读取所选文件。")
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray {
        val buffer = ByteArray(16 * 1024)
        val result = ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (result.size() + count > limit) error("文件超过 ${limit / (1024 * 1024)} MiB。")
            result.write(buffer, 0, count)
        }
        return result.toByteArray()
    }

    private fun work(block: suspend () -> Unit): Job = launchWork(block)

    private fun launchWork(block: suspend () -> Unit): Job = viewModelScope.launch {
        activeWorks++
        busy = true
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            message = error.message ?: "没有完成。"
        } finally {
            activeWorks--
            busy = activeWorks > 0
        }
    }

    private data class PositionUpdate(val id: String, val chapter: Int, val paragraph: Int, val offset: Int, val chapterId: String)


}

data class BookMatch(
    val chapterIndex: Int,
    val paragraphIndex: Int,
    val chapterTitle: String,
    val snippet: String,
    val offset: Int,
    val chapterId: String,
)
