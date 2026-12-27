package app.justread.reader

import app.justread.text.ReaderParagraph

/** 原文、显示段落与其偏移表一起参与预排版和缓存，翻页时只查当前段。 */
internal class ChapterText(val raw: List<String>, display: (String) -> ReaderParagraph) {
    private val mapped = raw.map(display)
    val paragraphs = mapped.map { it.text }

    /** 从书库锚点定位到当前排版，转换两端都避开 UTF-16 代理对内部。 */
    fun toDisplay(source: Anchor): Anchor {
        val at = source.clamped(raw)
        val line = mapped.getOrNull(at.paragraph) ?: return Anchor()
        return Anchor(at.paragraph, line.displayOffset(at.offset)).clamped(paragraphs)
    }

    /** 查找、选区、分页和滚动均提供显示坐标。 */
    fun toSource(display: Anchor): Anchor {
        val at = display.clamped(paragraphs)
        val line = mapped.getOrNull(at.paragraph) ?: return Anchor()
        return Anchor(at.paragraph, line.sourceOffset(at.offset)).clamped(raw)
    }

    /** 当前段内的新增字符可能共用一个原文位置，保留本次选中的确切显示字符。 */
    fun positionAt(display: Anchor): ReaderPosition {
        val at = display.clamped(paragraphs)
        return ReaderPosition(toSource(at), mapped.getOrNull(at.paragraph), at)
    }

    /** 书签在页边界属于下一页，唯独段尾属于该段最后一页。 */
    fun onPage(source: Anchor, slices: List<PageSlice>): Boolean {
        val line = paragraphs.getOrNull(source.paragraph) ?: return false
        val offset = toDisplay(source).offset
        return slices.any { slice ->
            slice.paragraphIndex == source.paragraph && offset >= slice.start &&
                (offset < slice.end || (offset == slice.end && slice.end == line.length))
        }
    }

    /** 一处原文可能生成多个显示字符。仅同一次净化可保留其中的精确命中。 */
    fun displayOf(source: Anchor, line: ReaderParagraph?, exact: Anchor?): Anchor =
        if (exact != null && line === mapped.getOrNull(exact.paragraph)) exact else toDisplay(source)
}

/** 书签与摘记在截取可见预览和仓库的 240 单元上限处都不能留下半个代理对。 */
internal fun String.asNoteQuote(): String = take(240).dropLastWhile { it.isHighSurrogate() }

/** 只保存 [source]。当前显示位置在规则切换或重新打开章节后从原文重新计算。 */
internal class ReaderPosition(
    val source: Anchor,
    private val line: ReaderParagraph? = null,
    private val exact: Anchor? = null,
) {
    fun displayedIn(text: ChapterText): Anchor = text.displayOf(source, line, exact)
}
