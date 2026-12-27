package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.domain.ReaderMark
import app.justread.domain.readerParagraph
import app.justread.domain.matches
import app.justread.ui.LibraryViewModel
import kotlinx.coroutines.CancellationException

internal data class MarkJump(val book: Book, val chapter: Int, val paragraph: Int, val offset: Int, val body: List<String>)

/** Recheck the live binding after local I/O. Never fetch a chapter to try to revive a stale mark. */
internal suspend fun verifiedMarkJump(
    file: LibraryFile, mark: ReaderMark, read: suspend (String, String) -> List<String>, latest: () -> LibraryFile,
): MarkJump? {
    val book = file.books.singleOrNull { it.id == mark.bookId } ?: return null
    val index = book.boundChapterIndex(mark.sourceId, mark.chapterId) ?: return null
    val chapter = book.chapters[index]
    if (!mark.matches(book, chapter) || !chapter.cached || mark !in file.marks) return null
    val body = try {
        read(book.id, chapter.id)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return null
    }
    val raw = body.getOrNull(mark.paragraphIndex) ?: return null
    val current = latest()
    val owner = current.books.singleOrNull { it.id == book.id } ?: return null
    if (owner.sourceId != book.sourceId || owner.url != book.url || owner.archiveKey != book.archiveKey || owner.metadataOnly ||
        owner.chapters.getOrNull(index) != chapter || current.marks.singleOrNull { it.id == mark.id } != mark) return null
    val line = current.readerParagraph(owner, raw)
    val offset = mark.offset(raw, line.text) ?: return null
    // 两个入口都把跳转交还原文坐标；只有显示位置可参与选区核验。
    return MarkJump(owner, index, mark.paragraphIndex, line.sourceOffset(offset), body)
}

internal suspend fun LibraryViewModel.openMark(mark: ReaderMark, onJump: (MarkJump) -> Unit) {
    val jump = verifiedMarkJump(library.value.file, mark, ::paragraphs) { library.value.file }
    if (jump == null) message = "标注已失效，无法核对原文。" else onJump(jump)
}

internal fun ReaderMark.unavailableLabel(book: Book?): String = when {
    book == null -> "书籍已移除"
    book.chapters.none { it.id == chapterId } -> "章节或版本已变化"
    sourceId != book.chapters.first { it.id == chapterId }.sourceOf(book) -> "书源已变化"
    else -> "正文缺失、已变化或选区无法核对"
}
