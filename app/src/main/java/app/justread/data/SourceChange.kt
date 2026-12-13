package app.justread.data

import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChangeSourceSettings
import app.justread.domain.LibraryFile
import app.justread.source.SearchHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class ChangeStatus { Skipped, Missing, Matched }
internal data class Candidate(val source: BookSource, val book: Book, val words: Int = 0)
internal data class SourceChange(val book: Book, val candidates: List<Candidate>, val failures: Int = 0) {
    val status: ChangeStatus get() = when {
        candidates.isNotEmpty() -> ChangeStatus.Matched
        !book.remote -> ChangeStatus.Skipped
        else -> ChangeStatus.Missing
    }
}
internal data class ChangeSummary(val changed: Int, val failed: Int, val skipped: Int, val reasons: List<String> = emptyList())

/**
 * Only explicit, enabled sources. A failed site cannot spoil the rest of a preview.
 * [onPreview] 在每次新增候选后回传该书的当前结果，让换源面板在全部书源查完前展示候选。
 */
internal suspend fun planSourceChanges(
    books: List<Book>, sources: List<BookSource>, options: ChangeSourceSettings,
    search: suspend (BookSource, String) -> List<SearchHit>, load: suspend (BookSource, SearchHit) -> Book,
    single: Boolean = false, keyword: String? = null,
    measure: suspend (Book, BookSource, Book) -> Int = { _, _, _ -> 0 },
    progress: (String) -> Unit = {},
    onPreview: (SourceChange) -> Unit = {},
): List<SourceChange> {
    val eligible = sources.filter { it.enabled && it.searchUrl.isNotBlank() }.distinctBy { it.url }
    return books.distinctBy { it.id }.mapIndexed { index, book ->
        currentCoroutineContext().ensureActive()
        if (!book.remote && !single) return@mapIndexed SourceChange(book, emptyList())
        val title = book.title.matchKey()
        val author = book.author.matchKey()
        fun matches(name: String, by: String) = title.isNotBlank() && name.matchKey() == title &&
            (!options.checkAuthor || author.isEmpty() || by.matchKey().contains(author))
        val candidates = mutableListOf<Candidate>()
        var failures = 0
        for ((i, source) in eligible.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (book.sourceId == source.url) continue
            progress("${index + 1}/${books.size} · ${book.title} · 书源 ${i + 1}/${eligible.size}")
            try {
                val hit = search(source, keyword?.trim()?.ifBlank { null } ?: book.title).firstOrNull {
                    it.sourceUrl == source.url && matches(it.name, it.author)
                } ?: continue
                val loaded = load(source, hit)
                if (loaded.sourceId != source.url || !matches(loaded.title, loaded.author) || loaded.chapters.none { !it.volume && !it.locked }) continue
                val changed = if (single) {
                    val words = try { measure(book, source, loaded) }
                        catch (e: CancellationException) { throw e } catch (_: Exception) { 0 }
                    candidates += Candidate(source, loaded, words)
                    true
                } else if (candidates.isEmpty() || loaded.chapters.size > candidates.first().book.chapters.size) {
                    candidates.clear()
                    candidates += Candidate(source, loaded)
                    true
                } else false
                if (changed) onPreview(SourceChange(book, candidates.toList(), failures))
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failures++ }
        }
        if (single && options.sortByWordCount) candidates.sortByDescending { it.words }
        SourceChange(book, candidates, failures)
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
