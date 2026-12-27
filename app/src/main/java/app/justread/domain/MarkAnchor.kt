package app.justread.domain

import app.justread.text.ReaderParagraph
import app.justread.text.TextRules

/** 阅读器在排版时保留每段的原文对应关系，搜索与标注核验仍只需要显示文字。 */
internal fun LibraryFile.readerParagraph(book: Book, raw: String): ReaderParagraph =
    TextRules.paragraph(raw, textRules, book, settings.cleanText)

/** Keep selection coordinates in the same text the reader lays out. */
internal fun LibraryFile.markDisplay(book: Book, raw: String): String = when {
    !settings.cleanText -> raw
    textRules.isEmpty() -> raw.trim()
    else -> TextRules.apply(raw.trim(), textRules, book, title = false, clean = true)
}

internal fun ReaderMark.matches(book: Book, chapter: ChapterMeta): Boolean =
    bookId == book.id && !book.metadataOnly && sourceId == chapter.sourceOf(book) &&
        chapterId.isNotBlank() && chapterId == chapter.id && !chapter.volume
