package app.justread.ui.screens

import app.justread.data.hasInvalidMarks
import app.justread.domain.BookSource
import app.justread.domain.SourceCheckRecord
import app.justread.domain.SubscriptionDef

/** 管理页按保存的发现开关筛选，停用的书源和暂未配置发现地址的书源也可以预设该开关。 */
internal fun filterManagedSources(
    sources: List<BookSource>,
    records: List<SourceCheckRecord>,
    query: String,
    filter: String,
    group: String,
): List<BookSource> {
    val matches = filterSources(sources, records, query, filter, group)
    return when (filter) {
        "invalid" -> matches.filter { it.hasInvalidMarks() }
        "exploreOn" -> matches.filter { it.enabledExplore }
        "exploreOff" -> matches.filterNot { it.enabledExplore }
        else -> matches
    }
}

/** 名称或地址、类型、自动更新标记同时生效。标记只作记录，不触发拉取。 */
internal fun filterSubscriptions(
    definitions: List<SubscriptionDef>,
    query: String,
    type: Int,
    autoUpdate: Boolean?,
): List<SubscriptionDef> {
    val needle = query.trim()
    return definitions.filter { def ->
        (type == -1 || def.type == type) && (autoUpdate == null || def.autoUpdate == autoUpdate) &&
            (def.name.contains(needle, ignoreCase = true) || def.url.contains(needle, ignoreCase = true))
    }.sortedBy { it.customOrder }
}

/** 保留结果顺序。仅在非批量模式传 null，空集合表示没有可导出或操作的记录。 */
internal fun <T, K> selectionTargets(visible: List<T>, selected: Set<K>?, keyOf: (T) -> K): List<T> =
    if (selected == null) visible else visible.filter { keyOf(it) in selected }

/** 书源和订阅共用的选择范围。筛选变窄时丢弃隐藏项，范围为空时不回退到全部。 */
internal class VisibleSelection<K>(private val visible: Set<K>, previous: Set<K>) {
    val visibleCount = visible.size
    val checked = previous.intersect(visible)
    val allChecked = visible.isNotEmpty() && checked.size == visible.size

    /** 部分选中时补齐当前结果，全部选中时清空。 */
    fun toggleAll(): Set<K> = if (allChecked) emptySet() else visible

    /** 反选以当前结果为全集，排除筛选前留下的键。 */
    fun inverted(): Set<K> = visible - checked
}
