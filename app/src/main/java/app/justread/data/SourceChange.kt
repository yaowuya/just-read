package app.justread.data

import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChapterMeta
import app.justread.domain.ChangeSourceSettings
import app.justread.domain.LibraryFile
import app.justread.source.SearchHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicInteger

internal enum class ChangeStatus { Skipped, Missing, Matched }
internal data class Candidate(val source: BookSource, val book: Book, val words: Int = 0)

/** 正文校验前先检查目标章有没有可用地址，卷标题和未购章节都不能作为换源目标。 */
internal fun ChapterMeta?.canLoadSourceChapter(): Boolean =
    this != null && !volume && !locked && !url.isNullOrBlank()

internal data class SourceChange(val book: Book, val candidates: List<Candidate>, val failures: Int = 0) {
    val status: ChangeStatus get() = when {
        candidates.isNotEmpty() -> ChangeStatus.Matched
        !book.remote -> ChangeStatus.Skipped
        else -> ChangeStatus.Missing
    }
}
internal data class ChangeSummary(val changed: Int, val failed: Int, val skipped: Int, val reasons: List<String> = emptyList())

/** 同一本书同时进行的换源搜索数；与发现搜索一致，既不按书源数创建协程，也不让单个慢源阻塞整轮。 */
private const val SOURCE_CHANGE_WORKERS = 24

/** 单个书源搜索的兜底时限；网络栈本身还有连接/读取超时，这里覆盖 DNS 等未计入的等待。 */
private const val SOURCE_CHANGE_SEARCH_TIMEOUT_MS = 15_000L

/** 单个书源从搜索到目录/字数测量的总时限，避免命中后加载目录把 worker 长期占住。 */
private const val SOURCE_CHANGE_SOURCE_TIMEOUT_MS = 30_000L

/** 字数测量只是排序辅助；超时保留候选并显示“字数待验证”，不能丢掉已匹配的书源。 */
private const val SOURCE_CHANGE_MEASURE_TIMEOUT_MS = 10_000L

private data class SourceOutcome(
    val index: Int,
    val candidate: Candidate?,
    val failed: Boolean,
)

/**
 * 子协程内抛出的 [CancellationException] 会被 coroutineScope 当成普通取消而静默结束；
 * 来源自身抛出的取消需要保留原串行实现的语义，继续向上传播。
 */
private class SourceScanCancelled(
    val cancellation: CancellationException,
) : RuntimeException(cancellation)

/**
 * Only explicit, enabled sources. A failed site cannot spoil the rest of a preview.
 * 来源搜索按 [SOURCE_CHANGE_WORKERS] 并发执行，每完成一个来源就回报进度；候选随到随回传，
 * 因此 10k 级书源库不会因为某个站点挂起而停在第一个来源。
 * [skip] 用于续扫时跳过已完成的来源；[onSourceDone] 在每个来源完成后回报其 URL 和是否失败。
 */
internal suspend fun planSourceChanges(
    books: List<Book>, sources: List<BookSource>, options: ChangeSourceSettings,
    search: suspend (BookSource, String) -> List<SearchHit>, load: suspend (BookSource, SearchHit) -> Book,
    single: Boolean = false, keyword: String? = null,
    measure: suspend (Book, BookSource, Book) -> Int = { _, _, _ -> 0 },
    progress: (String) -> Unit = {},
    onPreview: (SourceChange) -> Unit = {},
    skip: Set<String> = emptySet(),
    onSourceDone: (String, Boolean) -> Unit = { _, _ -> },
): List<SourceChange> {
    val eligible = sources.filter { it.enabled && it.searchUrl.isNotBlank() && it.url !in skip }.distinctBy { it.url }
    val word = keyword?.trim()?.ifBlank { null }
    return books.distinctBy { it.id }.mapIndexed { index, book ->
        currentCoroutineContext().ensureActive()
        if (!book.remote && !single) return@mapIndexed SourceChange(book, emptyList())
        val title = book.title.matchKey()
        val author = book.author.matchKey()
        fun matches(name: String, by: String) = title.isNotBlank() && name.matchKey() == title &&
            (!options.checkAuthor || author.isEmpty() || by.matchKey().contains(author))
        val candidates = TreeMap<Int, Candidate>()
        var best: Candidate? = null
        var bestIndex = Int.MAX_VALUE
        var failures = 0
        fun publish() {
            val visible = if (single) candidates.values.toList() else listOfNotNull(best)
            onPreview(SourceChange(book, visible, failures))
        }
        try {
            coroutineScope {
                val next = AtomicInteger()
                val merge = Mutex()
                var completed = 0
                repeat(minOf(eligible.size, SOURCE_CHANGE_WORKERS)) {
                    launch {
                        while (true) {
                            val i = next.getAndIncrement()
                            val source = eligible.getOrNull(i) ?: break
                            currentCoroutineContext().ensureActive()
                            val outcome = try {
                                withTimeout(SOURCE_CHANGE_SOURCE_TIMEOUT_MS) {
                                    val noMatch = SourceOutcome(i, null, false)
                                    if (book.sourceId == source.url) return@withTimeout noMatch
                                    val hit = withTimeout(SOURCE_CHANGE_SEARCH_TIMEOUT_MS) {
                                        search(source, word ?: book.title)
                                    }.firstOrNull { it.sourceUrl == source.url && matches(it.name, it.author) }
                                        ?: return@withTimeout noMatch
                                    val loaded = load(source, hit)
                                    if (loaded.sourceId != source.url || !matches(loaded.title, loaded.author)) {
                                        return@withTimeout noMatch
                                    }
                                    val canMeasure = !loaded.metadataOnly && loaded.chapters.any { it.canLoadSourceChapter() }
                                    // 单书列表还展示仅有书目信息的候选。批量会直接选择目标，必须有可读章节。
                                    if (!single && !canMeasure) return@withTimeout noMatch
                                    val words = if (single && canMeasure && options.sortByWordCount) {
                                        try {
                                            withTimeout(SOURCE_CHANGE_MEASURE_TIMEOUT_MS) { measure(book, source, loaded) }
                                        } catch (_: TimeoutCancellationException) { 0 }
                                        catch (e: CancellationException) { throw e }
                                        catch (_: Exception) { 0 }
                                    } else 0
                                    SourceOutcome(i, Candidate(source, loaded, words), false)
                                }
                            } catch (_: TimeoutCancellationException) {
                                SourceOutcome(i, null, true)
                            } catch (cancelled: CancellationException) {
                                if (!currentCoroutineContext().isActive) throw cancelled
                                throw SourceScanCancelled(cancelled)
                            } catch (_: Exception) {
                                SourceOutcome(i, null, true)
                            }
                            merge.withLock {
                                completed++
                                onSourceDone(eligible[outcome.index].url, outcome.failed)
                                if (outcome.failed) failures++
                                val candidate = outcome.candidate
                                if (candidate != null) {
                                    if (single) {
                                        candidates[outcome.index] = candidate
                                    } else {
                                        val size = candidate.book.chapters.size
                                        val bestSize = best?.book?.chapters?.size ?: -1
                                        // 保持原串行规则：章节更多者胜；数量相同则靠前的来源胜。
                                        if (size > bestSize || (size == bestSize && outcome.index < bestIndex)) {
                                            best = candidate
                                            bestIndex = outcome.index
                                        }
                                    }
                                    publish()
                                }
                                progress("${index + 1}/${books.size} · ${book.title} · 书源 $completed/${eligible.size}")
                            }
                        }
                    }
                }
            }
        } catch (cancelled: SourceScanCancelled) {
            throw cancelled.cancellation
        }
        val visible = if (single) {
            val list = candidates.values.toMutableList()
            if (options.sortByWordCount) list.sortByDescending { it.words }
            list
        } else {
            listOfNotNull(best)
        }
        SourceChange(book, visible, failures)
    }
}

/** Successful editions are committed independently, never rolled back by the next failed book. */
internal suspend fun applySourceChanges(
    items: List<SourceChange>, apply: suspend (SourceChange, Candidate) -> Book?,
): ChangeSummary {
    var changed = 0
    val failed = mutableListOf<String>()
    for (item in items) {
        currentCoroutineContext().ensureActive()
        val picked = item.candidates.firstOrNull() ?: continue
        try {
            if (apply(item, picked) != null) changed++
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { failed += "${item.book.title}：${e.message ?: "未换源"}" }
    }
    return ChangeSummary(changed, failed.size, items.size - changed - failed.size, failed)
}

/** Keep the annotation's provenance. Its logical location can move, but old text is not new proof. */
internal fun LibraryFile.rebindBook(
    current: Book, candidate: Book, target: Int, fetched: List<String>, position: Pair<Int, Int>, options: ChangeSourceSettings,
): LibraryFile {
    require(fetched.isNotEmpty() && target in candidate.chapters.indices)
    val (paragraph, offset) = if (options.migrateReadingProgress) position else 0 to 0
    val fraction = (fetched.take(paragraph).sumOf { it.length } + offset).toFloat() / fetched.sumOf { it.length }.coerceAtLeast(1)
    val updated = candidate.copy(id = current.id, title = current.title,
        author = if (options.migrateAuthor) current.author else candidate.author,
        description = if (options.migrateRemark) current.description else candidate.description,
        category = if (options.migrateCategory) current.category else candidate.category,
        coverUrl = if (options.migrateCover) current.coverUrl ?: candidate.coverUrl else candidate.coverUrl,
        coverStyle = if (options.migrateCover) current.coverStyle else candidate.coverStyle,
        coverRevision = if (options.migrateCover && current.coverUrl != null) current.coverRevision else candidate.coverRevision,
        chapterIndex = target, paragraphIndex = paragraph, characterOffset = offset, chapterFraction = fraction.coerceIn(0f, 1f),
        lastOpenedAt = current.lastOpenedAt, groupIds = current.groupIds, addedAt = current.addedAt,
        pinned = current.pinned, finished = current.finished && options.migrateReadingProgress, inShelf = true,
        chapters = candidate.chapters.mapIndexed { i, chapter ->
            val cached = !options.deleteCachedChapters && i == target
            chapter.copy(cached = cached, paragraphCount = if (cached) fetched.size else 0)
        })
    val index = EditionIndex(current, candidate)
    val mapped = notes.map { note ->
        if (note.bookId != current.id || !current.remote) return@map note
        val chapter = index.match(note.chapterIndex).index
        if (chapter != target) return@map note.copy(chapterIndex = chapter)
        val quote = note.quote.matchKey()
        val at = if (quote.isEmpty()) null else fetched.indices.singleOrNull { fetched[it].matchKey().contains(quote) }
        val line = at ?: note.paragraphIndex.coerceIn(fetched.indices)
        note.copy(chapterIndex = chapter, paragraphIndex = line, characterOffset = note.characterOffset.coerceIn(0, fetched[line].length))
    }
    return copy(books = books.map { if (it.id == current.id) updated else it }, notes = mapped)
}
