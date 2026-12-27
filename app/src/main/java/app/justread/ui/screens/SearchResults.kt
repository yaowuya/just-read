package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.source.SearchHit

/** 备注只用于判断本地书籍是否命中，不参与书源查询、历史记录或结果筛选。 */
internal fun Book.matchesLocalSearch(keyword: String, exact: Boolean): Boolean {
    val word = keyword.trim()
    if (word.isEmpty()) return false
    if (matchesSearch(title, author, word, exact)) return true
    return if (exact) remark.trim().equals(word, ignoreCase = true) else remark.contains(word, ignoreCase = true)
}

/** 不同源可以返回同一详情地址，用长度划分两个地址，避免列表复用另一版本的条目。 */
internal val RemoteBook.resultKey: String
    get() = "live:${hit.sourceUrl.length}:${hit.sourceUrl}${hit.bookUrl}"

/** 在架标记、隐藏和打开详情都按来源和详情地址匹配。 */
internal val SearchHit.shelfKey get() = sourceUrl to bookUrl

/**
 * 从当前搜索结果生成可见的详情入口，保留换源候选和原始顺序。合并模式用 null 表示无标题分区。
 * 隐藏在架书籍时，合并模式隐藏整本书，按书源展示时只隐藏在架的具体版本。
 */
internal fun searchResultGroups(
    merged: List<List<SearchHit>>,
    bySource: Boolean = false,
    filter: String = "",
    hidden: Set<Pair<String?, String?>> = emptySet(),
    exactWord: String? = null,
): Map<String?, List<RemoteBook>> {
    val word = filter.trim()
    // 同一详情地址的多个来源可能使用不同书名。只展示命中的版本，换源仍保留整组候选。
    fun matches(hit: SearchHit) = (exactWord == null || matchesSearch(hit.name, hit.author, exactWord, exact = true)) &&
        (word.isEmpty() || matchesSearch(hit.name, hit.author, word, exact = false))
    if (!bySource) {
        val books = merged.mapNotNull { versions ->
            if (hidden.isNotEmpty() && versions.any { it.shelfKey in hidden }) return@mapNotNull null
            versions.firstOrNull(::matches)?.let { RemoteBook(it, versions) }
        }
        return if (books.isEmpty()) emptyMap() else mapOf(null to books)
    }
    val groups = linkedMapOf<String?, MutableList<RemoteBook>>()
    for (versions in merged) {
        for (hit in versions) {
            if (!matches(hit) || hit.shelfKey in hidden) continue
            groups.getOrPut(hit.sourceUrl) { mutableListOf() }.add(RemoteBook(hit, versions))
        }
    }
    return groups
}
