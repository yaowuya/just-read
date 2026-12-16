package app.justread.reader

import kotlin.math.roundToInt

/**
 * One measured run of a paragraph on a page. [start] and [end] are UTF-16
 * offsets inside the source paragraph, so a slice can always be traced back
 * to the exact characters it shows. [text] is the raw source text without the
 * display-only indent.
 */
data class PageSlice(
    val paragraphIndex: Int,
    val text: String,
    val indent: Boolean,
    val start: Int = 0,
    val end: Int = text.length,
) {
    val length: Int get() = text.length
}

/** A reading position: a paragraph plus a UTF-16 offset inside it. */
data class Anchor(
    val paragraph: Int = 0,
    val offset: Int = 0,
) {
    fun clamped(paragraphs: List<String>): Anchor {
        if (paragraphs.isEmpty()) return Anchor(0, 0)
        val p = paragraph.coerceIn(0, paragraphs.lastIndex)
        return Anchor(p, paragraphs[p].safeOffset(offset))
    }
}

/** The same destination can be retried after a failed load without losing the search or end jump. */
internal data class ChapterJump(val chapter: Int, val anchor: Anchor, val toEnd: Boolean = false, val query: String? = null) {
    fun resolve(paragraphs: List<String>, display: (String) -> String = { it }): Anchor {
        if (paragraphs.isEmpty()) return Anchor()
        val index = if (toEnd) paragraphs.lastIndex else anchor.paragraph.coerceIn(paragraphs.indices)
        val text = display(paragraphs[index])
        val match = query?.let { text.indexOf(it) } ?: -1
        val offset = when {
            toEnd -> text.length
            match >= 0 -> match
            else -> anchor.offset
        }
        return Anchor(index, text.safeOffset(offset))
    }

    /** Bind the anchor to the same cleaned paragraphs that will be displayed and measured. */
    fun prepareLanding(
        raw: List<String>,
        display: (String) -> String,
        measure: (List<String>) -> List<List<PageSlice>>,
    ): ChapterLanding {
        val paragraphs = raw.map(display)
        return ChapterLanding(paragraphs, resolve(paragraphs), measure(paragraphs))
    }
}

internal data class ChapterLanding(
    val paragraphs: List<String>,
    val anchor: Anchor,
    val pages: List<List<PageSlice>>,
)

private fun String.safeOffset(offset: Int): Int {
    val at = offset.coerceIn(0, length)
    return if (splitsPair(at)) at - 1 else at
}

private fun String.splitsPair(index: Int) =
    index in 1 until length && this[index].isLowSurrogate() && this[index - 1].isHighSurrogate()

internal fun paragraphGap(itemIndex: Int, start: Int, gap: Int): Int =
    if (itemIndex > 0 && start == 0) gap else 0

/** Build once per displayed chapter. Turning a page or scrolling a line then costs O(1). */
internal class ChapterOffsets(paragraphs: List<String>) {
    private val starts = LongArray(paragraphs.size + 1).apply {
        paragraphs.forEachIndexed { index, text -> this[index + 1] = this[index] + text.length }
    }

    fun localFraction(anchor: Anchor): Float {
        if (starts.size <= 1) return 0f
        val index = anchor.paragraph.coerceIn(0, starts.size - 2)
        val offset = (starts[index] + anchor.offset).coerceIn(starts[index], starts[index + 1])
        return (offset + 2 * index).toFloat() / (starts.last() + 2 * (starts.size - 2)).coerceAtLeast(1)
    }

    fun percent(chapter: Int, chapterCount: Int, anchor: Anchor, finished: Boolean): Int {
        if (finished) return 100
        if (chapterCount <= 0 || starts.size == 1) return 0
        val p = anchor.paragraph.coerceIn(0, starts.lastIndex - 1)
        val offset = (starts[p] + anchor.offset).coerceIn(starts[p], starts[p + 1])
        val length = starts.last().coerceAtLeast(1L)
        if (chapter == chapterCount - 1 && offset == length) return 100
        return ((chapter + offset.toDouble() / length) * 100 / chapterCount).roundToInt().coerceIn(0, 99)
    }
}

/**
 * Splits chapter paragraphs into pages. [measure] returns the height of the
 * exact string it is given, including the two-ideograph indent when applied.
 * The reader enables opening indents for scheme B; callers using the original
 * layout retain a flush first paragraph. Continuation slices are always flush.
 *
 * Slices never lose or duplicate characters: joining every slice of a
 * paragraph reproduces the paragraph. Page cuts avoid leaving a closing mark
 * alone at the top of the next page or an opening mark alone at the bottom of
 * this one, and never split a surrogate pair.
 */
fun paginate(
    paragraphs: List<String>,
    pageHeight: Int,
    gap: Int,
    measure: (String) -> Int,
): List<List<PageSlice>> = paginate(paragraphs, pageHeight, gap, false) { text, indent ->
    measure(displayText(text, indent))
}

/** Native layout takes a first-line margin separately so text offsets always refer to the source. */
internal fun paginate(
    paragraphs: List<String>, pageHeight: Int, gap: Int, indentOpening: Boolean, measure: (String, Boolean) -> Int,
): List<List<PageSlice>> {
    if (paragraphs.isEmpty() || pageHeight <= 0) return emptyList()
    val pages = mutableListOf<MutableList<PageSlice>>()
    var current = mutableListOf<PageSlice>()
    var used = 0

    fun flush() {
        if (current.isNotEmpty()) {
            pages += current
            current = mutableListOf()
            used = 0
        }
    }

    paragraphs.forEachIndexed { index, raw ->
        var cursor = 0
        while (cursor < raw.length) {
            val indent = (indentOpening || index != 0) && cursor == 0
            if (pageHeight - used <= 0) flush()
            val spacing = paragraphGap(current.size, cursor, gap)
            val space = pageHeight - used - spacing
            val fit = fitCount(raw, cursor, indent, space, measure)
            if (fit.count == 0 && current.isNotEmpty()) {
                flush()
                continue
            }
            // Even an oversized character must fit as a whole code point.
            val end = if (fit.count == 0) cursor + Character.charCount(raw.codePointAt(cursor))
                else safeCut(raw, cursor, cursor + fit.count)
            val slice = raw.substring(cursor, end)
            val height = if (end == cursor + fit.count) fit.height else measure(slice, indent)
            current += PageSlice(index, slice, indent, cursor, end)
            used += spacing + height
            cursor = end
            if (cursor < raw.length) flush()
        }
    }
    flush()
    return pages
}

/** Character range selected on one page (or one scrolled paragraph). */
data class PageSelection(
    val page: Int,
    val startSlice: Int,
    val start: Int,
    val endSlice: Int,
    val end: Int,
) {
    val empty: Boolean get() = startSlice == endSlice && start == end

    /** A stationary press selects a grapheme or a Latin word. Drag ranges are already explicit. */
    internal fun withDefaultRange(slices: List<PageSlice>): PageSelection {
        if (!empty) return this
        val slice = slices.getOrNull(startSlice) ?: return this
        val text = slice.text
        if (text.isEmpty()) return this
        var at = (start - slice.start).coerceIn(text.indices)
        while (at > 0 && text[at].isWhitespace()) at--
        val boundaries = java.text.BreakIterator.getCharacterInstance().apply { setText(text) }
        var right = boundaries.following(at)
        var left = boundaries.previous()
        if (text[left].isLatinWordPart()) {
            while (left > 0 && text[left - 1].isLatinWordPart()) left--
            while (right < text.length && text[right].isLatinWordPart()) right++
        }
        return copy(start = slice.start + left, end = slice.start + right)
    }

    fun quote(slices: List<PageSlice>): String {
        if (slices.isEmpty()) return ""
        val from = startSlice.coerceIn(0, slices.lastIndex)
        val to = endSlice.coerceIn(from, slices.lastIndex)
        val builder = StringBuilder()
        for (index in from..to) {
            val slice = slices[index]
            val begin = if (index == startSlice) (start - slice.start).coerceIn(0, slice.length) else 0
            val finish = if (index == endSlice) (end - slice.start).coerceIn(0, slice.length) else slice.length
            if (finish > begin) builder.append(slice.text, begin, finish)
        }
        return builder.toString().trim()
    }
}

fun displayText(text: String, indent: Boolean): String =
    if (indent) "　　$text" else text

/** First page that shows [paragraphIndex], or its predecessor when skipped. */
fun pageOfParagraph(pages: List<List<PageSlice>>, paragraphIndex: Int): Int =
    pageOfAnchor(pages, paragraphIndex, 0)

/**
 * Page that shows the character at [paragraphIndex] + [offset]. An offset at
 * the very end of a paragraph lands on that paragraph's last slice. When the
 * anchor was skipped (an empty paragraph), the nearest preceding page wins.
 */
fun pageOfAnchor(pages: List<List<PageSlice>>, paragraphIndex: Int, offset: Int): Int =
    itemOfAnchor(pages.size, Anchor(paragraphIndex, offset)) { pages[it].first() }

/** Page and scroll item starts are ordered by paragraph, then by character. */
internal inline fun itemOfAnchor(size: Int, anchor: Anchor, first: (Int) -> PageSlice): Int {
    var low = 0
    var high = size
    while (low < high) {
        val mid = (low + high) ushr 1
        val slice = first(mid)
        if (slice.paragraphIndex < anchor.paragraph ||
            (slice.paragraphIndex == anchor.paragraph && slice.start <= anchor.offset)
        ) low = mid + 1 else high = mid
    }
    return (low - 1).coerceAtLeast(0)
}

fun pageOfAnchor(pages: List<List<PageSlice>>, anchor: Anchor): Int =
    pageOfAnchor(pages, anchor.paragraph, anchor.offset)

/** Anchor of the first character shown on [page]. */
fun anchorOfPage(pages: List<List<PageSlice>>, page: Int): Anchor {
    val slice = pages.getOrNull(page)?.firstOrNull() ?: return Anchor(0, 0)
    return Anchor(slice.paragraphIndex, slice.start)
}

/** Last anchor that still belongs to [page] (exclusive end of its last slice). */
fun endAnchorOfPage(pages: List<List<PageSlice>>, page: Int): Anchor {
    val slice = pages.getOrNull(page)?.lastOrNull() ?: return Anchor(0, 0)
    return Anchor(slice.paragraphIndex, slice.end)
}

fun pageText(pages: List<List<PageSlice>>, page: Int): String =
    pages.getOrNull(page)?.joinToString("") { it.text }.orEmpty()

/** Bound each lazy item's layout even for an imported chapter with no paragraph breaks. */
internal fun scrollSlices(paragraphs: List<String>, indentOpening: Boolean = false): List<PageSlice> = buildList {
    paragraphs.forEachIndexed { index, text ->
        if (text.isBlank()) return@forEachIndexed
        var start = 0
        while (start < text.length) {
            val limit = start + minOf(1024, text.length - start)
            val end = safeCut(text, start, if (text.splitsPair(limit)) limit - 1 else limit)
            add(PageSlice(index, text.substring(start, end), (indentOpening || index != 0) && start == 0, start, end))
            start = end
        }
    }
}

private data class Fit(val count: Int, val height: Int)

/** Probe a bounded prefix first. Only grow the search window when that prefix fits. */
private fun fitCount(
    text: String,
    from: Int,
    indent: Boolean,
    space: Int,
    measure: (String, Boolean) -> Int,
): Fit {
    if (space <= 0) return Fit(0, 0)
    val remaining = text.length - from
    var best = 0
    var height = 0
    fun fits(count: Int): Boolean {
        val end = from + count
        val next = if (text.splitsPair(end)) end + 1 else end
        val measured = measure(text.substring(from, next), indent)
        if (measured > space) return false
        best = next - from
        height = measured
        return true
    }
    var high = minOf(remaining, 256)
    while (fits(high)) {
        if (best == remaining) return Fit(best, height)
        high = best + minOf(best, remaining - best)
    }
    while (high - best > 1) {
        val mid = (best + high) ushr 1
        if (!fits(mid)) high = mid
    }
    return Fit(best, height)
}

private const val NO_LINE_START = "，。！？；：、）》〉」』】〕〗〙〛’”％‰℃°…—,.!?;:)]}>"
private const val NO_LINE_END = "（(《〈「『【〔〖〘〚‘“[{<"

/**
 * Moves a page cut backwards so the next page never opens with a closing
 * mark and this page never ends with an opening mark. Returns [end] unchanged
 * when no legal cut exists.
 */
private fun safeCut(text: String, start: Int, end: Int): Int {
    if (end >= text.length || end <= start) return end
    var cut = end
    // Measuring an isolated prefix makes any partial word look like a legal line end.
    // Prefer a nearby word boundary, but allow progress on long URLs and unbroken text.
    if (text[cut - 1].isLatinWordPart() && text[cut].isLatinWordPart()) {
        val lower = maxOf(start, cut - 40)
        var word = cut
        while (word > lower && text[word - 1].isLatinWordPart()) word--
        if (word > start && !text[word - 1].isLatinWordPart()) cut = word
    }
    while (cut > start) {
        val next = text.indexOfFirstNonSpace(cut)
        val last = text.indexOfLastNonSpace(start, cut)
        val opensNext = next >= 0 && NO_LINE_START.indexOf(text[next]) >= 0
        val closesHere = last >= 0 && NO_LINE_END.indexOf(text[last]) >= 0
        if (!opensNext && !closesHere) break
        var previous = cut - 1
        if (previous > start && Character.isLowSurrogate(text[previous]) && Character.isHighSurrogate(text[previous - 1])) {
            previous -= 1
        }
        cut = previous
    }
    if (cut <= start) return end
    // Never split a surrogate pair at the final cut.
    if (Character.isLowSurrogate(text[cut]) && Character.isHighSurrogate(text[cut - 1])) cut -= 1
    return if (cut > start) cut else end
}

private fun Char.isLatinWordPart(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this == '\'' || this == '’'

private fun String.indexOfFirstNonSpace(from: Int): Int {
    var index = from
    while (index < length && this[index].isWhitespace()) index++
    return if (index < length) index else -1
}

private fun String.indexOfLastNonSpace(from: Int, until: Int): Int {
    var index = until - 1
    while (index >= from && this[index].isWhitespace()) index--
    return if (index >= from) index else -1
}
