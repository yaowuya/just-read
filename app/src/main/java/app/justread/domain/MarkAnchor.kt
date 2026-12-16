package app.justread.domain

import app.justread.text.TextRules

/** Keep selection coordinates in the same text the reader lays out. */
internal fun LibraryFile.markDisplay(book: Book, raw: String): String = when {
    !settings.cleanText -> raw
    textRules.isEmpty() -> raw.trim()
    else -> TextRules.apply(raw.trim(), textRules, book, title = false, clean = true)
}

internal fun ReaderMark.matches(book: Book, chapter: ChapterMeta): Boolean =
    bookId == book.id && !book.metadataOnly && sourceId == chapter.sourceOf(book) &&
        chapterId.isNotBlank() && chapterId == chapter.id && !chapter.volume
