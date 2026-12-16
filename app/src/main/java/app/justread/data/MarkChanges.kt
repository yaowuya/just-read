package app.justread.data

import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.domain.ReaderMark
import app.justread.domain.markDisplay
import app.justread.domain.matches

/** The reader captures the source, raw text and prior mark when the editor opens. */
internal data class MarkTarget(
    val book: Book,
    val chapterIndex: Int,
    val paragraphIndex: Int,
    val raw: String,
    val selectedText: String?,
    val existing: ReaderMark?,
)

private fun ReaderMark.sameParagraph(other: ReaderMark) = bookId == other.bookId && sourceId == other.sourceId &&
    chapterId == other.chapterId && paragraphIndex == other.paragraphIndex && fingerprint == other.fingerprint

internal fun LibraryFile.saveMark(
    target: MarkTarget, color: String, note: String,
    read: (String, String) -> List<String>, newIdentity: () -> Pair<String, Long>,
): LibraryFile {
    val stale = "书籍来源、章节或段落已变化，未保存标注。"
    val book = books.singleOrNull { it.id == target.book.id } ?: error(stale)
    val chapter = book.chapters.getOrNull(target.chapterIndex) ?: error(stale)
    val expected = target.book.chapters.getOrNull(target.chapterIndex) ?: error(stale)
    check(book.sourceId == target.book.sourceId && book.url == target.book.url && book.archiveKey == target.book.archiveKey &&
        chapter.id == expected.id && chapter.url == expected.url && chapter.cached && !chapter.volume && !book.metadataOnly) { stale }
    val raw = read(book.id, chapter.id).getOrNull(target.paragraphIndex) ?: error(stale)
    check(raw.isNotBlank() && raw == target.raw) { stale }
    check(ReaderMark.validNote(note)) { "标注备注不能超过 240 个字符或包含空字符。" }
    check(color in setOf("amber", "mint", "blue")) { "标注颜色无效。" }
    val quote = target.selectedText
    val related = marks.filter { it.matches(book, chapter) && it.paragraphIndex == target.paragraphIndex &&
        it.fingerprint == ReaderMark.fingerprint(raw) }
    val previous = related.firstOrNull { it.selectedText == quote }
    check(previous == target.existing) { "这条标注已变化，请重新打开。" }
    val display = markDisplay(book, raw)
    check(display.isNotBlank()) { stale }
    if (quote != null) {
        check(ReaderMark.validSelection(quote) && ReaderMark.hasUniqueOccurrence(raw, quote) &&
            (display == raw || display == raw.trim()) && display.contains(quote)) { "选中文字已变化、过长或不唯一。" }
        val start = raw.indexOf(quote)
        for (mark in related) {
            val text = mark.selectedText ?: continue
            if (text == quote) continue
            val at = mark.offset(raw) ?: continue
            check(start >= at + text.length || at >= start + quote.length) { "选中文字不能与已有选区重叠。" }
        }
    }
    val mark = previous?.copy(color = color, note = note) ?: run {
        check(marks.count { it.bookId == book.id } < ReaderMark.MAX_PER_BOOK) { "每本书最多 100 条标注。" }
        val (id, time) = newIdentity()
        check(marks.none { it.id == id }) { "标注标识重复，请重试。" }
        ReaderMark(id, book.id, chapter.sourceOf(book), chapter.id, target.paragraphIndex, ReaderMark.fingerprint(raw),
            color, note, time, quote)
    }
    return copy(marks = listOf(mark) + marks.filterNot { it == previous })
}

/** Undo restores the original binding, even for an orphan. Never overwrite a newer edit. */
internal fun LibraryFile.changeMarkRemoval(
    mark: ReaderMark, undo: Boolean, read: (String, String) -> List<String> = { _, _ -> emptyList() },
): LibraryFile {
    if (!undo) {
        check(marks.singleOrNull { it.id == mark.id } == mark) { "这条标注已变化，未删除。" }
        return copy(marks = marks - mark)
    }
    check(marks.count { it.bookId == mark.bookId } < ReaderMark.MAX_PER_BOOK) { "标注已满，无法撤销。" }
    check(marks.none { it.id == mark.id || (it.sameParagraph(mark) && it.selectedText == mark.selectedText) }) {
        "已有相同标注，未覆盖现有记录。"
    }
    val quote = mark.selectedText
    if (quote != null) {
        val otherRanges = marks.filter { it.sameParagraph(mark) && it.selectedText != null }
        if (otherRanges.isNotEmpty()) {
            val raw = read(mark.bookId, mark.chapterId).getOrNull(mark.paragraphIndex) ?: error("无法核对原文，未撤销。")
            val start = mark.offset(raw) ?: error("原文已变化，未撤销。")
            for (other in otherRanges) {
                val at = other.offset(raw) ?: continue
                check(at >= start + quote.length || start >= at + other.selectedText.orEmpty().length) {
                    "选区与新标注重叠，未覆盖现有记录。"
                }
            }
        }
    }
    return copy(marks = (marks + mark).sortedByDescending { it.createdAt })
}
