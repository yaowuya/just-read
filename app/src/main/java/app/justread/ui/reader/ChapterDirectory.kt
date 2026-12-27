package app.justread.ui.reader

import app.justread.domain.Book
import app.justread.domain.ChapterMeta

/** 章号直达与目录点击共用可读性检查。搜索预览可以折叠卷，但不能打开卷页。 */
internal fun ChapterMeta.canOpenFromDirectory(book: Book, allowVolumes: Boolean): Boolean = when {
    book.metadataOnly -> false
    volume -> allowVolumes
    cached -> true
    else -> !locked && !url.isNullOrBlank() && sourceOf(book) != null
}

/** 后续章节只按当前章之后的目录范围筛选，跳读过的书无法据此判定每章是否已读。 */
internal enum class DirectoryFilter(val label: String) {
    All("全部"), Cached("已缓存"), Later("后续章节"),
}

/** 按原目录划分卷，卷前的序言或整本无分卷的书自成一组，始终保留原始下标。 */
internal class ChapterDirectory(private val chapters: List<ChapterMeta>) {
    private val sections = (chapters.indices.filter { it == 0 || chapters[it].volume } + chapters.size)
        .zipWithNext { start, end -> start until end }

    /** 连续或末尾的空卷保留入口，但没有可折叠的子章。 */
    val volumes: Set<Int> = sections.filter { chapters[it.first].volume && it.first < it.last }
        .mapTo(mutableSetOf()) { it.first }

    /** 目录左侧序号与阅读器一致，卷标题也占一项。无效输入不能被夹到首章或末章。 */
    fun indexForNumber(input: String): Int? {
        val number = input.trim().takeIf { it.all(Char::isDigit) }?.toIntOrNull() ?: return null
        return if (number in 1..chapters.size) number - 1 else null
    }

    /** 定位时只展开目标所在的卷，保留其余卷的折叠选择。 */
    fun reveal(collapsed: Set<Int>, chapter: Int): Set<Int> {
        val start = sections.firstOrNull { chapter in it }?.first ?: return collapsed
        return collapsed - start
    }

    /** 搜索和快速筛选临时列出整本书中的命中项，退出后沿用之前的折叠状态。 */
    fun rows(
        collapsed: Set<Int> = emptySet(),
        descending: Boolean = false,
        query: String = "",
        filter: DirectoryFilter = DirectoryFilter.All,
        currentChapter: Int? = null,
    ): List<Int> {
        val needle = query.trim()
        if (needle.isEmpty() && filter == DirectoryFilter.All) return groupedRows(collapsed, descending)
        val matches = chapters.indices.filter { index ->
            val chapter = chapters[index]
            val included = when (filter) {
                DirectoryFilter.All -> true
                DirectoryFilter.Cached -> chapter.cached && !chapter.volume
                DirectoryFilter.Later -> currentChapter != null && index > currentChapter && !chapter.volume
            }
            included && (needle.isEmpty() || chapter.catalogLabel.contains(needle, ignoreCase = true))
        }
        return if (descending) matches.asReversed() else matches
    }

    // 倒序时分别倒排卷和卷内章节，使折叠开关始终在所属章节上方。
    private fun groupedRows(collapsed: Set<Int>, descending: Boolean): List<Int> = buildList {
        for (section in if (descending) sections.asReversed() else sections) {
            val header = section.first
            val body = if (chapters[header].volume) {
                add(header)
                if (header in collapsed) continue
                header + 1..section.last
            } else section
            addAll(if (descending) body.reversed() else body)
        }
    }
}
