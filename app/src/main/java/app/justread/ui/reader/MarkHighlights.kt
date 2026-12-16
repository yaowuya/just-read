package app.justread.ui.reader

import androidx.compose.ui.graphics.Color
import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.ReaderMark
import app.justread.domain.matches

data class MarkHighlight(val range: IntRange, val color: Color) {
    fun clip(start: Int, end: Int): IntRange? =
        (maxOf(start, range.first) until minOf(end, range.last + 1)).takeUnless { it.isEmpty() }
}

internal fun markTint(color: String) = when (color) {
    "amber" -> Color(0xFFE5C28F)
    "mint" -> Color(0xFF4A8B74)
    else -> Color(0xFF2878F0)
}

internal fun markHighlights(
    marks: List<ReaderMark>, book: Book, chapter: ChapterMeta, raw: List<String>, displayed: List<String>,
): Map<Int, List<MarkHighlight>> {
    val highlights = mutableMapOf<Int, MutableList<MarkHighlight>>()
    // Paint the paragraph first so individual ranges stay visible on top of it.
    for (mark in marks.filter { it.matches(book, chapter) }.sortedBy { it.selectedText != null }) {
        val index = mark.paragraphIndex
        val text = displayed.getOrNull(index) ?: continue
        val start = mark.offset(raw.getOrNull(index) ?: continue, text) ?: continue
        val end = start + (mark.selectedText?.length ?: text.length)
        val parts = highlights.getOrPut(index) { mutableListOf() }
        if (mark.selectedText == null && parts.isNotEmpty()) continue
        parts += MarkHighlight(start until end, markTint(mark.color).copy(alpha = 0.4f))
    }
    return highlights
}
