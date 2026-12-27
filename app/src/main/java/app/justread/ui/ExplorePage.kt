package app.justread.ui

import app.justread.domain.BookSource
import app.justread.source.SearchHit

/** 分类翻页绑定建立会话时的地址模板和规则内容。重命名与排序不影响已打开的分类。 */
internal fun BookSource.canReuseExplore(sources: List<BookSource>): Boolean = sources.any {
    it.url == url && it.enabled && it.enabledExplore && it.exploreUrl.isNotBlank() &&
        it.exploreUrl == exploreUrl && it.rawJson == rawJson
}

/** 追加时去重，主动跳页和刷新则替换结果。空页不丢弃上一次可用的内容。 */
internal data class ExplorePage(val number: Int = 1, val hits: List<SearchHit> = emptyList(), val more: Boolean = true) {
    fun receive(page: Int, batch: List<SearchHit>, append: Boolean): ExplorePage {
        val next = (if (append) hits + batch else batch).distinctBy { it.sourceUrl to it.bookUrl }
        return when {
            append && next.size == hits.size -> copy(more = false)
            next.isEmpty() -> this
            else -> ExplorePage(page, next)
        }
    }
}
