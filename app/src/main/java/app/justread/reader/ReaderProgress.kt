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

/** 只有完整本地书可以按字数加权。目录不全或章长异常时交回原有的章节估算。 */
private val Book.hasLocalLengths: Boolean
    get() = !remote && localChapterLengths.isNotEmpty() &&
        localChapterLengths.size == chapters.size && tocCount <= chapters.size

private fun weightedProgress(before: Long, length: Long, total: Long, fraction: Float): Float =
    ((before + fraction.coerceIn(0f, 1f) * length) / total).coerceIn(0f, 1f)

/** 书架和详情只取一次进度：同一趟检查章长并累计，不复制前面的章节或为每本书保留索引。 */
fun Book.localProgress(chapter: Int, fraction: Float): Float? {
    if (!hasLocalLengths || chapter !in localChapterLengths.indices) return null
    var total = 0L
    var before = 0L
    var length = 0L
    localChapterLengths.forEachIndexed { index, count ->
        if (count <= 0) return null
        if (index == chapter) {
            before = total
            length = count.toLong()
        }
        total += count
    }
    return weightedProgress(before, length, total, fraction)
}

/** 阅读时按章长表建一次前缀和，滑动、翻页和跳章只查两个端点。 */
internal class LocalProgressIndex private constructor(private val starts: LongArray) {
    companion object {
        fun from(book: Book): LocalProgressIndex? {
            if (book.finished || !book.hasLocalLengths) return null
            val starts = LongArray(book.localChapterLengths.size + 1)
            book.localChapterLengths.forEachIndexed { index, count ->
                if (count <= 0) return null
                starts[index + 1] = starts[index] + count
            }
            return LocalProgressIndex(starts)
        }
    }

    fun progress(chapter: Int, fraction: Float): Float? {
        if (chapter !in 0 until starts.lastIndex) return null
        val before = starts[chapter]
        return weightedProgress(before, starts[chapter + 1] - before, starts.last(), fraction)
    }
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
