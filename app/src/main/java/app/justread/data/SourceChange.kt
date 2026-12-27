package app.justread.data

import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChapterMeta
import app.justread.domain.ChangeSourceSettings
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.domain.ReaderMark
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

/** 换源候选。words 仅对 [wordChapterId] 这一章有效；0 表示未测到（未测、超时或不适用），不是可展示的字数。 */
internal data class Candidate(
    val source: BookSource,
    val book: Book,
    /** 按 Unicode code point 计的非空白字符数；超时、未测或不适用时为 0。 */
    val words: Int = 0,
    /** words 所属的章节 id；只有 words > 0 时才写入，null 表示没有可信字数。 */
    val wordChapterId: String? = null,
)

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
internal data class ChangeResult(
    val book: Book?,
    val unmigratedMarks: Int = 0,
    val unmigratedNotes: Int = 0,
)
internal data class ChangeSummary(
    val changed: Int,
    val failed: Int,
    val skipped: Int,
    val reasons: List<String> = emptyList(),
    val unmigratedMarks: Int = 0,
    val unmigratedNotes: Int = 0,
)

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
 * [resetPosition] 为 true 时选 "book" 的测量起点，但还须 options.migrateReadingProgress 为 false 才从书首（卷首）测，否则仍按当前章；只影响字数排序，不改阅读进度。
 */
internal suspend fun planSourceChanges(
    books: List<Book>, sources: List<BookSource>, options: ChangeSourceSettings,
    search: suspend (BookSource, String) -> List<SearchHit>, load: suspend (BookSource, SearchHit) -> Book,
    single: Boolean = false, keyword: String? = null,
    measure: suspend (BookSource, Book, Int) -> Int = { _, _, _ -> 0 },
    progress: (String) -> Unit = {},
    onPreview: (SourceChange) -> Unit = {},
    skip: Set<String> = emptySet(),
    onSourceDone: (String, Boolean) -> Unit = { _, _ -> },
    resetPosition: Boolean = false,
): List<SourceChange> {
    val eligible = sources.filter { it.enabled && it.searchUrl.isNotBlank() && it.url !in skip }.distinctBy { it.url }
    val word = keyword?.trim()?.ifBlank { null }
    return books.distinctBy { it.id }.mapIndexed { index, book ->
        currentCoroutineContext().ensureActive()
        if (!book.remote && !single) return@mapIndexed SourceChange(book, emptyList())
        val title = book.title.matchKey()
        val author = book.author.matchKey()
        val measureFrom = sourceChangeStart(book, if (resetPosition) "book" else "chapter", options)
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
                            var matched: Candidate? = null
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
                                    val found = Candidate(source, loaded)
                                    matched = found
                                    if (!single || !canMeasure) return@withTimeout SourceOutcome(i, found, false)
                                    val target = matchEdition(measureFrom, loaded).index
                                    val chapter = loaded.chapters[target]
                                    if (!chapter.canLoadSourceChapter()) return@withTimeout SourceOutcome(i, found, false)
                                    // 字数与排序独立。测量耗尽时限时仍保留已解析的候选。
                                    val words = try {
                                        withTimeout(SOURCE_CHANGE_MEASURE_TIMEOUT_MS) { measure(source, loaded, target) }
                                    } catch (_: TimeoutCancellationException) { 0 }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { 0 }
                                    SourceOutcome(i, found.copy(words = words, wordChapterId = chapter.id.takeIf { words > 0 }), false)
                                }
                            } catch (_: TimeoutCancellationException) {
                                SourceOutcome(i, matched, failed = matched == null)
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
): ChangeSummary = applySourceChangesReporting(items) { item, picked ->
    apply(item, picked)?.let { ChangeResult(it) }
}

internal suspend fun applySourceChangesReporting(
    items: List<SourceChange>, apply: suspend (SourceChange, Candidate) -> ChangeResult?,
): ChangeSummary {
    var changed = 0
    var unmigratedMarks = 0
    var unmigratedNotes = 0
    val failed = mutableListOf<String>()
    for (item in items) {
        currentCoroutineContext().ensureActive()
        val picked = item.candidates.firstOrNull() ?: continue
        try {
            val result = apply(item, picked)
            if (result?.book != null) {
                changed++
                unmigratedMarks += result.unmigratedMarks
                unmigratedNotes += result.unmigratedNotes
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { failed += "${item.book.title}：${e.message ?: "未换源"}" }
    }
    return ChangeSummary(
        changed,
        failed.size,
        items.size - changed - failed.size,
        failed,
        unmigratedMarks,
        unmigratedNotes,
    )
}

internal data class ChapterAnnotationRebind(
    val file: LibraryFile,
    val unmigratedMarks: Int,
    val unmigratedNotes: Int = 0,
)
internal data class MarkRebind(val marks: List<ReaderMark>, val unmigrated: Int)

/**
 * Moves the current chapter's notes and marks onto a new chapter identity and body.
 *
 * A note migrates only when its fingerprint or quote identifies one paragraph in the new body;
 * an unverifiable note keeps its original anchor and is counted as unmigrated. A mark keeps its
 * exact selection only when that selection is unique in one new paragraph (or its old paragraph
 * fingerprint is unique); otherwise the original record is left intact and counted.
 */
internal fun LibraryFile.rebindChapterAnnotations(
    bookId: String,
    oldChapter: ChapterMeta,
    oldChapterIndex: Int,
    newChapter: ChapterMeta,
    newChapterIndex: Int,
    newSourceId: String?,
    body: List<String>,
): ChapterAnnotationRebind {
    fun belongs(note: Note): Boolean = note.bookId == bookId && (
        note.chapterId == oldChapter.id || (note.chapterId == null && note.chapterIndex == oldChapterIndex)
        )
    if (body.isEmpty()) {
        return ChapterAnnotationRebind(
            this,
            marks.count { it.bookId == bookId && it.chapterId == oldChapter.id },
            notes.count { belongs(it) },
        )
    }
    val sourceId = newChapter.sourceId ?: newSourceId
    var unmigratedNotes = 0
    val mappedNotes = notes.map { note ->
        if (!belongs(note)) {
            note
        } else {
            val at = locateNoteParagraph(body, note)
            if (at == null) {
                unmigratedNotes++
                note
            } else {
                note.copy(
                    chapterIndex = newChapterIndex,
                    chapterId = newChapter.id,
                    sourceId = sourceId,
                    paragraphIndex = at,
                    characterOffset = note.characterOffset.coerceIn(0, body[at].length),
                    paragraphFingerprint = ReaderMark.fingerprint(body[at]),
                )
            }
        }
    }
    val rebound = rebindMarksForChapter(marks, bookId, oldChapter.id, newChapter, sourceId, body)
    return ChapterAnnotationRebind(
        copy(notes = mappedNotes, marks = rebound.marks),
        rebound.unmigrated,
        unmigratedNotes,
    )
}

internal fun rebindMarksForChapter(
    marks: List<ReaderMark>,
    bookId: String,
    oldChapterId: String,
    newChapter: ChapterMeta,
    newSourceId: String?,
    body: List<String>,
): MarkRebind {
    if (body.isEmpty()) {
        return MarkRebind(marks, marks.count { it.bookId == bookId && it.chapterId == oldChapterId })
    }
    val sourceId = newChapter.sourceId ?: newSourceId
    var unmigrated = 0
    val mapped = marks.map { mark ->
        if (mark.bookId != bookId || mark.chapterId != oldChapterId) {
            mark
        } else {
            val at = locateMarkParagraph(body, mark)
            if (at == null) {
                unmigrated++
                mark
            } else {
                mark.copy(
                    chapterId = newChapter.id,
                    sourceId = sourceId,
                    paragraphIndex = at,
                    fingerprint = ReaderMark.fingerprint(body[at]),
                )
            }
        }
    }
    return MarkRebind(mapped, unmigrated)
}

private fun locateNoteParagraph(body: List<String>, note: Note): Int? {
    val fingerprint = note.paragraphFingerprint
    if (!fingerprint.isNullOrBlank()) {
        body.indices.filter { ReaderMark.fingerprint(body[it]) == fingerprint }.singleOrNull()?.let { return it }
    }
    val quote = note.quote.matchKey()
    if (quote.isNotEmpty()) {
        body.indices.filter { body[it].matchKey().contains(quote) }.singleOrNull()?.let { return it }
    }
    return null
}

private fun locateMarkParagraph(body: List<String>, mark: ReaderMark): Int? {
    val quote = mark.selectedText
    if (quote != null && ReaderMark.validSelection(quote)) {
        body.indices.filter { ReaderMark.hasUniqueOccurrence(body[it], quote) }.singleOrNull()?.let { return it }
    }
    return body.indices.filter { ReaderMark.fingerprint(body[it]) == mark.fingerprint }.singleOrNull()
}

/**
 * 提交整本换源及映射后的锚点；迁移进度时，只要新目录在落点处或之后包含旧目录没有的新可读章节，
 * 就撤销旧版的完读标记。保留旧封面元数据时，若本地尚无已缓存封面文件，则改用新源封面地址并将
 * `coverRevision` 置 0，便于后台自动补齐封面；标注位置可以移动，但旧正文不能当作新版本的原文证据。
 */
internal fun LibraryFile.rebindBook(
    current: Book, candidate: Book, target: Int, fetched: List<String>, position: Pair<Int, Int>, options: ChangeSourceSettings,
    hasLocalCover: Boolean = current.coverRevision != 0L,
    onUnmigrated: (Int) -> Unit = {},
): LibraryFile {
    require(fetched.isNotEmpty() && target in candidate.chapters.indices)
    val (paragraph, offset) = if (options.migrateReadingProgress) position else 0 to 0
    val fraction = (fetched.take(paragraph).sumOf { it.length } + offset).toFloat() / fetched.sumOf { it.length }.coerceAtLeast(1)
    val index = EditionIndex(current, candidate)
    val keepCover = options.migrateCover && hasLocalCover && current.coverUrl != null
    val resolvedCoverUrl = when {
        keepCover -> current.coverUrl
        options.migrateCover -> candidate.coverUrl ?: current.coverUrl
        else -> candidate.coverUrl
    }
    val resolvedCoverRevision = if (keepCover) current.coverRevision else 0L
    val updated = candidate.copy(id = current.id, title = current.title,
        author = if (options.migrateAuthor) current.author else candidate.author,
        description = if (options.migrateRemark) current.description else candidate.description,
        category = if (options.migrateCategory) current.category else candidate.category,
        coverUrl = resolvedCoverUrl,
        coverStyle = if (options.migrateCover) current.coverStyle else candidate.coverStyle,
        coverRevision = resolvedCoverRevision,
        chapterIndex = target, paragraphIndex = paragraph, characterOffset = offset, chapterFraction = fraction.coerceIn(0f, 1f),
        lastOpenedAt = current.lastOpenedAt, groupIds = current.groupIds, addedAt = current.addedAt,
        pinned = current.pinned, remark = current.remark,
        finished = current.finished && options.migrateReadingProgress && !hasNewReadableTail(current, candidate, target),
        inShelf = true,
        chapters = candidate.chapters.mapIndexed { i, chapter ->
            val cached = !options.deleteCachedChapters && i == target
            chapter.copy(cached = cached, paragraphCount = if (cached) fetched.size else 0)
        })
    val mapped = notes.map { note ->
        if (note.bookId != current.id || !current.remote) return@map note
        val chapter = index.match(note.chapterIndex).index
        val candidateChapter = candidate.chapters[chapter]
        val sourceId = candidateChapter.sourceOf(candidate)
        if (chapter != target) {
            return@map note.copy(chapterIndex = chapter, chapterId = candidateChapter.id, sourceId = sourceId)
        }
        val quote = note.quote.matchKey()
        val at = if (quote.isEmpty()) null else fetched.indices.singleOrNull { fetched[it].matchKey().contains(quote) }
        val line = at ?: note.paragraphIndex.coerceIn(fetched.indices)
        note.copy(
            chapterIndex = chapter,
            chapterId = candidateChapter.id,
            sourceId = sourceId,
            paragraphIndex = line,
            characterOffset = note.characterOffset.coerceIn(0, fetched[line].length),
            paragraphFingerprint = ReaderMark.fingerprint(fetched[line]),
        )
    }
    val oldChapter = current.chapters.getOrNull(current.chapterIndex)
    val newChapter = updated.chapters[target]
    // With progress migration off, target is chapter 0 while oldChapter is still the chapter the
    // user was reading. Never search that chapter's marks in a different chapter's body.
    val readingChapter = index.match(current.chapterIndex).index
    val rebound = if (current.remote && oldChapter != null && options.migrateReadingProgress && readingChapter == target) {
        rebindMarksForChapter(marks, current.id, oldChapter.id, newChapter, candidate.sourceId, fetched)
    } else {
        val pending = if (current.remote && oldChapter != null) {
            marks.count { it.bookId == current.id && it.chapterId == oldChapter.id }
        } else {
            0
        }
        MarkRebind(marks, pending)
    }
    onUnmigrated(rebound.unmigrated)
    return copy(
        books = books.map { if (it.id == current.id) updated else it },
        notes = mapped,
        marks = rebound.marks,
    )
}

/**
 * 判断新目录在换源落点处或之后是否包含旧目录未收录的新可读章节。
 * 若旧位置停在卷标题等非正文条目上，落点本身也计入候选新尾章；
 * 仅前插章节、重排旧章或末尾新增不可读条目时返回 false。
 */
internal fun hasNewReadableTail(
    current: Book,
    candidate: Book,
    target: Int,
    readable: (ChapterMeta) -> Boolean = { it.canLoadSourceChapter() },
): Boolean {
    if (target !in candidate.chapters.indices) return false
    val currentReadable = current.chapters.getOrNull(current.chapterIndex)?.let(readable) == true
    val tailStart = if (currentReadable) target + 1 else target
    if (tailStart >= candidate.chapters.size) return false
    val oldTitles = current.chapters.asSequence()
        .filter(readable)
        .mapTo(hashSetOf()) { it.title.matchKey() }
    return candidate.chapters.subList(tailStart, candidate.chapters.size).asSequence()
        .filter(readable)
        .any { it.title.matchKey() !in oldTitles }
}
