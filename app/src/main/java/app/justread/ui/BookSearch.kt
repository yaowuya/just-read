package app.justread.ui

import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.domain.markDisplay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val MAX_MATCHES = 100
private const val MAX_SEARCH_CHARS = 4 * 1024 * 1024

/** 一次搜索的范围标识：触及扫描或结果上限时不宣称已查遍全书。 */
internal data class BookSearchResult(val matches: List<BookMatch>, val truncated: Boolean)

/** 只搜索可见正文，逐次记录同段的非重叠命中。偏移和阅读页一样按 UTF-16 计算。 */
internal suspend fun searchSavedText(
    file: LibraryFile, book: Book, query: String, read: suspend (String) -> List<String>,
): BookSearchResult {
    val needle = query.trim()
    if (needle.isEmpty()) return BookSearchResult(emptyList(), false)
    val matches = mutableListOf<BookMatch>()
    var remaining = MAX_SEARCH_CHARS
    for ((index, chapter) in book.chapters.withIndex()) {
        if (!chapter.cached || chapter.volume) continue
        for ((paragraph, raw) in read(chapter.id).withIndex()) {
            currentCoroutineContext().ensureActive()
            remaining -= raw.length
            if (remaining < 0) return BookSearchResult(matches, true)
            val text = file.markDisplay(book, raw)
            var at = text.indexOf(needle)
            while (at >= 0) {
                if (matches.size == MAX_MATCHES) return BookSearchResult(matches, true)
                var start = (at - 12).coerceAtLeast(0)
                var end = (at + needle.length + 18).coerceAtMost(text.length)
                if (start > 0 && text[start].isLowSurrogate()) start--
                if (end < text.length && text[end - 1].isHighSurrogate()) end++
                matches += BookMatch(index, paragraph, chapter.title, text.substring(start, end), at, chapter.id)
                at = text.indexOf(needle, at + needle.length)
            }
        }
    }
    return BookSearchResult(matches, false)
}
