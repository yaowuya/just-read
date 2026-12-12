package app.justread.reader

import app.justread.domain.Book

/**
 * Reading progress derived from the saved position, never from how many
 * chapters happen to be cached. The denominator is the stored table of
 * contents when it is larger than the loaded chapter list.
 */
data class ReadingProgress(
    val percent: Float,
    val chapterPosition: Int,
    val totalChapters: Int,
    val fraction: Float,
    val estimated: Boolean,
)

/** UTF-16 offset of [paragraph] + [offset] inside the whole chapter body. */
fun chapterOffset(paragraphs: List<String>, paragraph: Int, offset: Int): Int {
    if (paragraphs.isEmpty()) return 0
    val index = paragraph.coerceIn(0, paragraphs.lastIndex)
    var total = 0
    for (i in 0 until index) total += paragraphs[i].length
    return total + offset.coerceIn(0, paragraphs[index].length)
}

fun chapterLength(paragraphs: List<String>): Int = paragraphs.sumOf { it.length }

/**
 * [tocCount] is the archived directory baseline; pass 0 when the book has
 * none. A remote book with fewer loaded chapters than its directory is
 * reported as [ReadingProgress.estimated].
 */
fun readingProgress(
    book: Book,
    chapter: Int,
    paragraph: Int,
    offset: Int,
    paragraphs: List<String>,
    tocCount: Int = 0,
): ReadingProgress {
    val loaded = book.chapters.size
    if (loaded == 0) return ReadingProgress(0f, 0, 0, 0f, false)
    val index = chapter.coerceIn(0, loaded - 1)
    val length = chapterLength(paragraphs)
    val at = chapterOffset(paragraphs, paragraph, offset)
    val fraction = if (length > 0) (at.toFloat() / length).coerceIn(0f, 1f) else 0f
    val total = maxOf(loaded, tocCount)
    val estimated = total > loaded
    val raw = (index + fraction).toFloat() / total * 100f
    val atEnd = index == total - 1 && fraction >= 1f
    val percent = when {
        book.finished || atEnd -> 100f
        else -> raw.coerceIn(0f, 99f)
    }
    return ReadingProgress(percent, index, total, fraction, estimated)
}

/** Local full text uses character weight. Partial catalogs always keep their stable TOC denominator. */
fun Book.localProgress(chapter: Int, fraction: Float): Float? {
    if (remote || localChapterLengths.size != chapters.size || chapter !in localChapterLengths.indices ||
        tocCount > chapters.size || localChapterLengths.any { it <= 0 }) return null
    val size = localChapterLengths.sumOf { it.toLong() }
    val before = localChapterLengths.take(chapter).sumOf { it.toLong() }
    return ((before + fraction.coerceIn(0f, 1f) * localChapterLengths[chapter]) / size).coerceIn(0f, 1f)
}

internal fun List<String>.textLength(): Int = sumOf { it.length } + 2 * (size - 1).coerceAtLeast(0)

internal fun List<String>.localFraction(paragraph: Int, offset: Int): Float =
    (chapterOffset(this, paragraph, offset) + 2 * paragraph).toFloat() / textLength().coerceAtLeast(1)

/** True when the anchor is at or past the last character of the chapter. */
fun atChapterEnd(paragraphs: List<String>, anchor: Anchor): Boolean {
    if (paragraphs.isEmpty()) return true
    val last = paragraphs.lastIndex
    return anchor.paragraph >= last && anchor.offset >= paragraphs[last].length
}

internal fun Book.draftKeyFor(noteId: String?, chapter: Int, paragraph: Int, offset: Int): String {
    // Preserve the pre-edition key for the primary archive and for imported books.
    val alternate = archiveKey?.takeIf { chapters.getOrNull(chapter)?.id?.startsWith("$id@") == true }
    return draftKey(noteId, id, sourceId ?: alternate, chapter, paragraph, offset)
}

/** Stable draft key: one draft per note, or per new-note position. */
fun draftKey(
    noteId: String?,
    bookId: String,
    sourceId: String?,
    chapter: Int,
    paragraph: Int,
    offset: Int,
): String = if (noteId != null) {
    "edit|$noteId"
} else {
    "new|$bookId|${sourceId.orEmpty()}|$chapter|$paragraph|$offset"
}

/** Short quote shown for a bookmark or a new note when nothing is selected. */
fun quoteAt(paragraphs: List<String>, anchor: Anchor, limit: Int = 80): String {
    val text = paragraphs.getOrNull(anchor.paragraph) ?: return ""
    val start = anchor.offset.coerceIn(0, text.length)
    return text.substring(start, (start + limit).coerceAtMost(text.length)).trim()
}
