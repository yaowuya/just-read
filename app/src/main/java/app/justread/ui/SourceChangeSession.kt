package app.justread.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.justread.data.LibraryRepository
import app.justread.data.SourceCandidateCache
import app.justread.data.SourceChange
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChangeSourceSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

internal data class ChangeRequest(
    val ids: List<String>, val sources: Set<String>, val options: ChangeSourceSettings,
    val single: Boolean, val keyword: String?,
    val resetPosition: Boolean = false,
    val allSources: Boolean = false,
)

private data class CandidateCacheKey(
    val bookId: String, val keyword: String?, val checkAuthor: Boolean, val scope: Set<String>?,
)

// The catalog is reusable at another reading position. Match and word-count labels are
// evaluated against the current chapter when displayed, not part of the search identity.
private fun ChangeRequest.cacheKey(): CandidateCacheKey? = ids.singleOrNull()?.takeIf { single }?.let {
    CandidateCacheKey(it, keyword, options.checkAuthor, sources.takeUnless { allSources })
}

private typealias ChangeScan = suspend (
    input: ChangeRequest,
    skip: Set<String>,
    progress: (String) -> Unit,
    onPreview: (SourceChange) -> Unit,
    onSourceDone: (String, Boolean) -> Unit,
) -> List<SourceChange>

/** 持有换源任务与候选；面板可主动将任务转到所属的 [scope]，查找本身不修改书籍。所有状态在主线程更新。 */
internal class SourceChangeSession(
    private val scope: CoroutineScope,
    private val disk: SourceCandidateCache? = null,
    private val scan: ChangeScan,
) {
    constructor(repository: LibraryRepository, scope: CoroutineScope, disk: SourceCandidateCache) : this(scope, disk, { input, skip, progress, onPreview, onSourceDone ->
        repository.setChangeSettings(input.options)
        repository.previewChanges(
            input.ids, input.sources, input.options, input.single, input.keyword,
            progress = progress, onPreview = onPreview, skip = skip, onSourceDone = onSourceDone,
            resetPosition = input.resetPosition,
        )
    })

    var request by mutableStateOf<ChangeRequest?>(null)
        private set
    var preview by mutableStateOf<List<SourceChange>?>(null)
        private set

    /** 搜索中逐条到达的候选；查找完成时由 [preview] 取代。 */
    var partial by mutableStateOf<List<SourceChange>>(emptyList())
        private set
    var status by mutableStateOf("")
        private set
    var searching by mutableStateOf(false)
        private set
    var inBackground by mutableStateOf(false)
        private set

    /** 当前结果来自上次完成搜索的缓存，尚未刷新。 */
    var fromCache by mutableStateOf(false)
        private set

    /** 用户主动停止后保留已有候选和已完成来源，等待续扫。 */
    var stopped by mutableStateOf(false)
        private set
    var progressDone by mutableStateOf(0)
        private set
    var progressTotal by mutableStateOf(0)
        private set
    /** 本轮终止的原因；未命中但有书源成功应答时不视为错误。 */
    var searchError by mutableStateOf<String?>(null)
        private set

    /** 单书本轮（含续扫）完成但失败的来源数，不依赖候选是否到达。 */
    var failedSources by mutableStateOf(0)
        private set

    private var job: Job? = null
    /** 单书本轮已经结束的来源：未命中和失败也无需在继续时重试。 */
    private val completedSources = linkedSetOf<String>()
    private val progressPattern = Regex("""书源\s+\d+/(\d+)\s*$""")

    private val remembered = linkedMapOf<CandidateCacheKey, List<SourceChange>>()

    /** 换到其他书不会隐式抢占当前后台扫描；同一任务可从原面板或书架重新打开。 */
    fun backgroundBlocks(ids: List<String>, single: Boolean): Boolean {
        val current = request ?: return false
        return inBackground && searching && (current.ids != ids || current.single != single)
    }

    /** 把当前扫描交回应用作用域，关闭面板不结束它。此时仍占用唯一的换源扫描槽。 */
    fun continueInBackground(input: ChangeRequest?): Boolean {
        if (input == null || request !== input || !searching) return false
        inBackground = true
        return true
    }

    /** 普通退出取消面板任务。转到后台后保留，直到重新打开并查看结果。 */
    fun close(input: ChangeRequest?) {
        if (input != null && request === input && !(inBackground && searching)) clear()
    }

    /** 先接回活跃任务，再读完成的本地候选；只有无缓存才启动首次查找。 */
    suspend fun open(input: ChangeRequest, book: Book, eligible: List<BookSource>) {
        if (request?.let { it.ids == input.ids && it.single == input.single } == true) return
        if (restore(input, book) || backgroundBlocks(input.ids, input.single)) return
        val before = request
        val saved = if (input.allSources) disk?.read(book, input.options.checkAuthor, eligible) else null
        if (request !== before) return  // 读盘期间另一面板已取得任务，不能覆盖它。
        if (saved != null) {
            remember(input, listOf(saved))
            restore(input, book)
        } else if (input.sources.isNotEmpty()) start(input, book)
    }

    /** 开始一轮新查找；旧缓存展示到本轮候选到达为止，不作为本轮的候选累计。 */
    fun start(input: ChangeRequest, book: Book? = null): Boolean {
        if (backgroundBlocks(input.ids, input.single)) return false
        clear()
        request = input
        partial = cached(input, book).orEmpty()
        fromCache = input.single && partial.isNotEmpty()
        searching = true
        progressTotal = input.sources.size
        status = if (partial.isNotEmpty()) "上次搜索结果 · 正在刷新…" else "正在查找…"
        launch(input)
        return true
    }

    /** 继续面板内暂停的单书查找，仍使用原请求；仓库跳过已完成和已停用的来源。 */
    fun resume(): Boolean {
        val input = request ?: return false
        if (!input.single || !stopped) return false
        searching = true
        stopped = false
        status = "继续查找…"
        launch(input)
        return true
    }

    private fun launch(input: ChangeRequest) {
        val skip = if (input.single) completedSources.toSet() else emptySet()
        val prior = partial.takeIf { input.single && !fromCache }.orEmpty()
        val priorFailures = failedSources
        // 停止、继续会复用同一个请求；用 Job 而非请求判断回调与清理是否属于当前运行。
        job = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext.job
            fun ownsScan() = job === owner && owner.isActive
            try {
                val result = scan(
                    input, skip,
                    { text -> if (ownsScan()) reportProgress(text, skip.size.takeIf { input.single }) },
                    { update -> if (ownsScan()) publishUpdate(update, prior, priorFailures) },
                    { url, failed -> if (ownsScan() && input.single) recordSource(url, failed) },
                )
                if (ownsScan()) finish(input, prior, priorFailures, result)
            } catch (cancelled: CancellationException) {
                if (ownsScan() && input.single) fail("查找已中断，请重试。")
                throw cancelled
            } catch (failure: Exception) {
                if (ownsScan()) fail(failure.message?.takeIf { it.isNotBlank() } ?: "查找失败。")
            } finally {
                if (job === owner) {
                    job = null
                    searching = false
                }
            }
        }
        job?.start()
    }

    private fun reportProgress(text: String, previousDone: Int?) {
        status = text
        if (previousDone == null) return
        // 完成数来自 URL 回调；仓库文本只补充本次仍可扫描的来源总数。
        val remainingTotal = progressPattern.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: return
        progressTotal = previousDone + remainingTotal
    }

    private fun publishUpdate(update: SourceChange, prior: List<SourceChange>, priorFailures: Int) {
        val merged = mergeResumedUpdate(prior.firstOrNull { it.book.id == update.book.id }, priorFailures, update)
        partial = partial.filterNot { it.book.id == update.book.id } + merged
        fromCache = false
    }

    private fun recordSource(url: String, failed: Boolean) {
        if (!completedSources.add(url)) return
        progressDone = completedSources.size
        if (failed) failedSources++
    }

    private suspend fun finish(input: ChangeRequest, prior: List<SourceChange>, priorFailures: Int, result: List<SourceChange>) {
        if (input.single) {
            progressTotal = progressDone
            if (failedSources > 0 && failedSources == progressDone) {
                fail("已查找的书源全部失败，请检查书源后重试。")
                return
            }
        } else {
            progressDone = progressTotal
        }
        val merged = if (input.single) mergeResumedResult(prior, priorFailures, result) else result
        if (input.allSources) merged.singleOrNull()?.let { disk?.write(it, input.options.checkAuthor) }
        preview = merged
        partial = merged
        remember(input, merged)
        fromCache = false
        status = "查找完成"
    }

    private fun fail(message: String) {
        searchError = message
        status = message
    }

    /** 打开面板时直接显示上次完成的结果，不立即联网；返回 false 表示没有可复用结果。 */
    fun restore(input: ChangeRequest, book: Book? = null): Boolean {
        if (backgroundBlocks(input.ids, input.single)) return false
        val cached = cached(input, book) ?: return false
        clear()
        request = input
        preview = cached
        partial = cached
        if (input.single) failedSources = cached.singleOrNull()?.failures ?: 0
        fromCache = true
        status = "上次搜索结果"
        return true
    }

    private fun cached(input: ChangeRequest, book: Book?): List<SourceChange>? =
        remembered[input.cacheKey()]?.map { saved ->
            saved.copy(book = book ?: saved.book, candidates = saved.candidates.filter { it.source.url in input.sources })
        }

    /** 停止但保留本轮候选和进度，仅本面板可继续，不能作为完成的扫描恢复。 */
    fun stop() {
        if (!searching) return
        searching = false
        stopped = true
        status = "已停止"
        cancelRun()
    }

    private fun cancelRun() {
        val previous = job
        job = null // 取消可能当场触发旧运行的清理，先撤销它的写入权。
        previous?.cancel()
    }

    private fun remember(input: ChangeRequest, result: List<SourceChange>) {
        val key = input.cacheKey() ?: return
        remembered.remove(key)
        remembered[key] = result
        while (remembered.size > 8) remembered.remove(remembered.keys.first())
    }

    /** 离开或放弃本轮查找，清空面板状态但保留已完成的缓存。 */
    fun clear() {
        cancelRun()
        preview = null
        partial = emptyList()
        completedSources.clear()
        failedSources = 0
        searchError = null
        searching = false
        inBackground = false
        fromCache = false
        stopped = false
        progressDone = 0
        progressTotal = 0
        request = null
        status = ""
    }
}

/**
 * 续扫时把暂停前的候选与剩余来源的最新累计结果合并；失败数用暂停前基数加剩余扫描累计，
 * 不能拿已经合并过的 partial 再累加，否则每次进度回调都会重复计数。
 */
internal fun mergeResumedUpdate(prior: SourceChange?, priorFailures: Int, update: SourceChange): SourceChange =
    if (prior == null && priorFailures == 0) update else update.copy(
        candidates = (update.candidates + prior?.candidates.orEmpty()).distinctBy { it.source.url },
        failures = priorFailures + update.failures,
    )

/** 续扫完成时保留暂停前已经找到的候选，不能只返回剩余来源的结果。 */
internal fun mergeResumedResult(
    previous: List<SourceChange>,
    priorFailures: Int,
    result: List<SourceChange>,
): List<SourceChange> = result.map { new ->
    mergeResumedUpdate(previous.firstOrNull { it.book.id == new.book.id }, priorFailures, new)
}
