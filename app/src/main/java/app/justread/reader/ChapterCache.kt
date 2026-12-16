package app.justread.reader

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.yield

/** Caching a body changes cached/paragraphCount, not the identity of a reader destination. */
internal fun Book.sameChapter(other: Book?, index: Int): Boolean {
    val expected = chapters.getOrNull(index) ?: return false
    val current = other?.chapters?.getOrNull(index) ?: return false
    return id == other.id && sourceId == other.sourceId && url == other.url && archiveKey == other.archiveKey &&
        expected.id == current.id && expected.url == current.url && expected.sourceId == current.sourceId
}

internal data class CacheProgress(
    val total: Int,
    val downloaded: Int = 0,
    val cached: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
) {
    val completed get() = downloaded + cached + skipped + failed
}

internal object ChapterCache {
    const val MAX_CLEAR = 5
    private const val CHANGED = "书籍来源或目录已变化，请重新打开缓存管理。"
    private const val WIFI = "已开启仅用 Wi-Fi 预读，请连接 Wi-Fi 后重试。"

    fun available(book: Book) = !book.sourceId.isNullOrBlank() && book.archiveKey == null && !book.metadataOnly
    private fun eligible(chapter: ChapterMeta) = !chapter.url.isNullOrBlank() && !chapter.volume && !chapter.vip && !chapter.paid

    fun choices(remaining: Int) = listOf(10, 20, 50, remaining).filter { it in 1..remaining }.distinct()

    /** Stop only unscheduled chapters. A completed download remains available even if the next fails. */
    suspend fun download(
        expected: Book, start: Int, count: Int,
        library: () -> LibraryFile, wifiConnected: () -> Boolean, stopped: () -> Boolean,
        report: (CacheProgress) -> Unit, fetch: suspend (Int) -> Boolean,
    ) {
        require(available(expected) && start in expected.chapters.indices && count in 1..(expected.chapters.size - start))
        fun bound(index: Int): ChapterMeta {
            val book = library().books.firstOrNull { it.id == expected.id } ?: error(CHANGED)
            check(available(book) && expected.sameChapter(book, index) && book.chapters.size == expected.chapters.size) { CHANGED }
            return book.chapters[index]
        }
        var progress = CacheProgress(count)
        for (index in start until start + count) {
            yield()
            if (stopped()) break
            val chapter = bound(index)
            progress = when {
                !eligible(chapter) -> progress.copy(skipped = progress.skipped + 1)
                chapter.cached -> progress.copy(cached = progress.cached + 1)
                else -> {
                    check(!library().settings.wifiOnlyDownloads || wifiConnected()) { WIFI }
                    val saved = try {
                        fetch(index)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) { false }
                    bound(index)
                    if (saved) progress.copy(downloaded = progress.downloaded + 1)
                    else {
                        check(!library().settings.wifiOnlyDownloads || wifiConnected()) { WIFI }
                        progress.copy(failed = progress.failed + 1)
                    }
                }
            }
            report(progress)
        }
    }

    fun clearable(book: Book, file: LibraryFile, reading: Int): List<Int> {
        if (!available(book)) return emptyList()
        val protected = hashSetOf(reading, book.chapterIndex)
        // The cache file is keyed by ID, not index. An alias can share a protected chapter's body.
        val ids = hashSetOf<String>()
        val seen = hashSetOf<String>()
        book.chapters.forEach { if (!seen.add(it.id)) ids.add(it.id) }
        file.notes.filter { it.bookId == book.id }.forEach { note ->
            protected.add(note.chapterIndex)
            note.chapterId?.let(ids::add)
        }
        file.marks.filter { it.bookId == book.id }.forEach { ids.add(it.chapterId) }
        return book.chapters.indices.filter { i ->
            val chapter = book.chapters[i]
            chapter.cached && eligible(chapter) && i !in protected && chapter.id !in ids
        }
    }

    /** Run again under the repository write lock, not just when displaying the picker. */
    fun validateRemoval(expected: Book, file: LibraryFile, reading: Int, selected: Set<Int>): Book {
        val current = file.books.firstOrNull { it.id == expected.id } ?: error(CHANGED)
        require(selected.size in 1..MAX_CLEAR) { "每次请选择 1–$MAX_CLEAR 章。" }
        check(available(expected) && selected.all { expected.sameChapter(current, it) }) { CHANGED }
        check(clearable(current, file, reading).containsAll(selected)) { "可清理章节已变化，请重新选择。" }
        return current
    }
}
