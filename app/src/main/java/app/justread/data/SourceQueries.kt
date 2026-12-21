package app.justread.data

import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChapterMeta
import app.justread.source.RemoteChapter
import app.justread.source.RetryPolicy
import app.justread.source.RuleEngine
import app.justread.source.RuleSession
import app.justread.source.SearchHit
import app.justread.source.SearchOptions
import app.justread.source.SourceHttp
import app.justread.source.SourceResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.security.MessageDigest

internal data class FetchedChapter(
    val paragraphs: List<String>,
    val variables: Map<String, String>,
)

internal class SourceQueries(private val http: SourceHttp) {
    suspend fun search(source: BookSource, word: String, page: Int): List<SearchHit> = runInterruptible(Dispatchers.IO) {
        val rules = RuleEngine.ruleObject(source.rawJson, "ruleSearch")
        val infoRules = RuleEngine.ruleObject(source.rawJson, "ruleBookInfo")
        val detailPattern = RuleEngine.bookUrlPattern(source.rawJson)
        val results = mutableListOf<SearchHit>()
        var lastFailure: Exception? = null
        var completed = false
        for (target in RuleEngine.searchTargets(source.searchUrl)) {
            try {
                // Search fans out over many sources; use one attempt unless the source itself
                // declares a request retry. Explicit retries still apply through fetch().
                val response = fetch(source, target, mapOf("key" to word, "page" to page.toString()), retry = false)
                val hits = RuleEngine.search(response.text, source.url, source.name, rules,
                    SearchOptions(pageUrl = response.finalUrl, urlPattern = detailPattern, infoRules = infoRules))
                completed = true
                results += hits
            } catch (failure: Exception) {
                if (Thread.currentThread().isInterrupted) throw failure
                lastFailure = failure
            }
        }
        if (!completed && lastFailure != null) throw lastFailure
        results.distinctBy { it.bookUrl }
    }

    suspend fun explore(source: BookSource, pageUrl: String): List<SearchHit> = runInterruptible(Dispatchers.IO) {
        val response = fetch(source, pageUrl, mapOf("page" to "1"))
        val exploreRules = RuleEngine.ruleObject(source.rawJson, "ruleExplore")
        // Legado only uses ruleExplore when it actually has a list rule; otherwise explore mirrors search.
        val rules = exploreRules?.takeIf { RuleEngine.field(it, "bookList").isNotBlank() }
            ?: RuleEngine.ruleObject(source.rawJson, "ruleSearch")
        RuleEngine.search(response.text, source.url, source.name, rules,
            SearchOptions(
                pageUrl = response.finalUrl,
                urlPattern = RuleEngine.bookUrlPattern(source.rawJson),
                infoRules = RuleEngine.ruleObject(source.rawJson, "ruleBookInfo"),
            ))
    }

    suspend fun refreshCover(source: BookSource, book: Book): Pair<String, ByteArray> = runInterruptible(Dispatchers.IO) {
        val response = fetch(source, book.url ?: error("没有书籍详情地址。"))
        val info = RuleEngine.infoFields(response.text, response.finalUrl, RuleEngine.ruleObject(source.rawJson, "ruleBookInfo"))
        val address = info.coverUrl ?: book.coverUrl ?: error("当前来源未提供封面。")
        address to downloadCover(source, address)
    }

    /** 首次入架已有封面地址，不再请求详情；与手动刷新共用校验、限流和解码。 */
    suspend fun fetchCover(source: BookSource, address: String): ByteArray = runInterruptible(Dispatchers.IO) {
        downloadCover(source, address)
    }

    private fun downloadCover(source: BookSource, address: String): ByteArray {
        check(RuleEngine.sameOrigin(source.url, address)) { "封面地址不属于当前书源，保留原封面。" }
        val request = RuleEngine.planRequest(source.url, source.rawJson, address, emptyMap())
        val image = http.execute(request, source.url, RuleEngine.paceMillis(source.rawJson), decodeText = false)
        val bitmap = if (image.mediaType.startsWith("image/")) decodeCover(image.bytes) else null
        checkNotNull(bitmap) { "没有读到有效图片，保留原封面。" }.recycle()
        return image.bytes
    }

    /** 单书换源可展示已取得的书目或目录。网络请求失败仍交给调用方处理。 */
    suspend fun catalog(source: BookSource, hit: SearchHit, now: Long, allowMetadataOnly: Boolean = false): Book = runInterruptible(Dispatchers.IO) {
        val session = RuleSession()
        val response = fetch(source, hit.bookUrl)
        val infoRules = RuleEngine.ruleObject(source.rawJson, "ruleBookInfo")
        val info = RuleEngine.infoFields(response.text, response.finalUrl, infoRules, session)
        val tocUrl = RuleEngine.tocUrl(response.text, response.finalUrl, infoRules, session)
        // Request slots see the same @put values as rule extraction, as Legado does.
        val first = if (RuleEngine.sameLink(tocUrl, response.finalUrl)) response else {
            fetch(source, tocUrl, session.snapshot())
        }
        val id = "net-${bookKey(source.url, hit.bookUrl)}"
        val chapters = catalogPages(source, first, session).mapIndexed { index, chapter ->
            ChapterMeta("$id-$index", chapter.title, chapter.url, vip = chapter.vip, paid = chapter.paid, volume = chapter.volume)
        }
        check(allowMetadataOnly || chapters.isNotEmpty()) { "没有从书源读到目录。" }
        val metadataOnly = allowMetadataOnly && (chapters.none { it.canLoadSourceChapter() } ||
            RuleEngine.field(RuleEngine.ruleObject(source.rawJson, "ruleContent"), "content").isBlank())
        Book(id = id, title = info.name.ifBlank { hit.name }, author = info.author.ifBlank { hit.author },
            description = info.intro.ifBlank { hit.intro }, category = info.kind.ifBlank { hit.category.ifBlank { "网络" } },
            coverStyle = hit.name.hashCode().mod(6), sourceLabel = source.name, addedAt = now,
            provenance = "来自你导入的书源 ${source.name}。", sourceId = source.url, url = hit.bookUrl,
            coverUrl = info.coverUrl ?: hit.coverUrl, latestChapter = info.lastChapter.ifBlank { hit.latestChapter },
            wordCount = info.wordCount.ifBlank { hit.wordCount }, updatedAt = info.updateTime,
            chapters = chapters, tocCount = chapters.size, metadataOnly = metadataOnly,
            sourceVariables = session.snapshot())
    }

    private fun catalogPages(source: BookSource, first: SourceResponse, session: RuleSession): List<RemoteChapter> {
        val rules = RuleEngine.ruleObject(source.rawJson, "ruleToc")
        val nextRule = RuleEngine.field(rules, "nextTocUrl")
        val unique = linkedMapOf<String, RemoteChapter>()
        var stalled = 0
        walkPages(source, first, nextRule, RuleEngine.MAX_TOC_PAGES, session = session) { response ->
            val before = unique.size
            val page = RuleEngine.chapters(response.text, response.finalUrl, source.url, rules, session)
            val forward = if (RuleEngine.tocReversed(rules)) page.asReversed() else page
            forward.forEach { chapter -> unique.putIfAbsent(chapter.url?.substringBefore('#') ?: "${chapter.title}:${chapter.volume}", chapter) }
            if (unique.size > RuleEngine.MAX_CHAPTERS) error("目录超过 ${RuleEngine.MAX_CHAPTERS} 章。")
            stalled = if (unique.size == before) stalled + 1 else 0
            stalled < RuleEngine.MAX_STALLED_TOC_PAGES
        }
        val collected = unique.values.toList()
        return if (RuleEngine.tocReversed(rules)) collected.asReversed() else collected
    }

    suspend fun content(
        source: BookSource,
        chapter: ChapterMeta,
        nextChapterUrl: String?,
        variables: Map<String, String> = emptyMap(),
    ): FetchedChapter = runInterruptible(Dispatchers.IO) {
        if (chapter.locked) error("这一章标记为付费。")
        val address = chapter.url ?: error("这一章没有正文地址。")
        val rules = RuleEngine.ruleObject(source.rawJson, "ruleContent")
        if (RuleEngine.field(rules, "content").isBlank()) error("书源缺少正文规则。")
        val session = RuleSession(variables)
        // @put values carried from detail/toc can feed request headers or the content URL.
        val first = fetch(source, address, session.snapshot())
        val boundary = nextChapterUrl?.let { RuleEngine.absUrl(first.finalUrl, it) }
        if (boundary != null && RuleEngine.sameLink(first.finalUrl, boundary) && !RuleEngine.sameLink(address, boundary)) {
            error("章节链接跳到了下一章。")
        }
        val body = mutableListOf<String>()
        var size = 0
        walkPages(
            source,
            first,
            RuleEngine.field(rules, "nextContentUrl"),
            RuleEngine.MAX_CONTENT_PAGES,
            boundary,
            session,
        ) { response ->
            val page = RuleEngine.pageParagraphs(response.text, response.finalUrl, rules, session = session)
            size += page.sumOf { it.length }
            if (size > RuleEngine.MAX_OUTPUT) error("这一章的正文超过读取上限。")
            body += page
            true
        }
        val paragraphs = RuleEngine.normalizeChapter(body, rules, chapter.title)
            .ifEmpty { error("没有读到这一章的正文。") }
        FetchedChapter(paragraphs, session.snapshot())
    }

    private fun walkPages(
        source: BookSource,
        first: SourceResponse,
        rule: String,
        cap: Int,
        boundary: String? = null,
        session: RuleSession = RuleSession(),
        accept: (SourceResponse) -> Boolean,
    ) {
        val visited = mutableSetOf<String>()
        val pending = ArrayDeque<String>()
        var current = first
        for (index in 0 until cap) {
            val actual = current.finalUrl.substringBefore('#')
            if (!visited.add(actual) || (boundary != null && index > 0 && RuleEngine.sameLink(actual, boundary))) break
            if (!accept(current) || rule.isBlank() || index + 1 == cap) break
            if (pending.isEmpty()) {
                val links = RuleEngine.paginationLinks(
                    current.text,
                    current.finalUrl,
                    source.url,
                    rule,
                    index == 0,
                    boundary,
                    session,
                )
                pending.addAll(links.filter { it.substringBefore('#') !in visited })
            }
            val next = pending.removeFirstOrNull() ?: break
            current = fetch(source, next, session.snapshot())
        }
    }

    private fun fetch(
        source: BookSource,
        template: String,
        variables: Map<String, String> = emptyMap(),
        retry: Boolean = true,
    ): SourceResponse {
        val request = RuleEngine.planRequest(source.url, source.rawJson, template, variables)
        val pace = RuleEngine.paceMillis(source.rawJson)
        val maxAttempts = request.retry?.plus(1) ?: if (retry) RetryPolicy.MAX_ATTEMPTS else 1
        var attempt = 0
        while (true) {
            try {
                return http.execute(request, source.url, pace)
            } catch (failure: Exception) {
                val canRetry = attempt < maxAttempts - 1 &&
                    RetryPolicy.isRetryable(failure) && !Thread.currentThread().isInterrupted
                if (!canRetry) throw failure
                attempt++
                Thread.sleep(RetryPolicy.delayBefore(attempt))
            }
        }
    }
}

private fun bookKey(source: String, url: String): String = MessageDigest.getInstance("SHA-256")
    .digest("$source\n$url".toByteArray()).take(16).joinToString("") { "%02x".format(it) }
