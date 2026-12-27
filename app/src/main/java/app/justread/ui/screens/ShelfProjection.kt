package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.ShelfGroup
import java.text.Collator
import java.util.Locale

/** 书架混排的分组和单书。时间取自完整书库，筛选只影响可见内容。 */
internal sealed interface ShelfEntry {
    val key: String
    val time: Long
    val addedAt: Long
    val title: String
    val pinned: Boolean
}

/** 分组的封面与计数仅包含当前筛选命中的成员。 */
internal data class ShelfFolderEntry(
    val group: ShelfGroup, val members: List<Book>, override val time: Long, override val addedAt: Long,
) : ShelfEntry {
    override val key: String get() = "group:${group.id}"
    override val title: String get() = group.name
    override val pinned: Boolean get() = false
}

/** 书籍条目的键同时用作批量操作的书籍 ID。 */
internal data class ShelfBookEntry(val book: Book) : ShelfEntry {
    override val key: String get() = book.id
    override val time: Long get() = book.lastOpenedAt ?: 0L
    override val addedAt: Long get() = book.addedAt
    override val title: String get() = book.title
    override val pinned: Boolean get() = book.pinned
}

/** 布局面板与列表共用书库的排序键，遇到未知值时都回到最近阅读。 */
internal enum class ShelfSort(val key: String, val label: String, val summary: String) {
    Recent("recent", "最近", "最近阅读的书排在前面。"),
    Added("added", "入架", "新入架的书排在前面。"),
    Title("title", "书名", "按书名或分组名排列。"),
    Author("author", "作者", "同一作者的书按书名排列。");

    companion object {
        /** 识别持久化的排序键，兼容旧书库中的未知选项。 */
        fun fromKey(key: String) = entries.firstOrNull { it.key == key } ?: Recent
    }
}

private fun shelfOrder(sort: ShelfSort): Comparator<ShelfEntry> {
    val pinnedFirst = compareByDescending<ShelfEntry> { it.pinned }
    return when (sort) {
        ShelfSort.Recent -> pinnedFirst.thenByDescending { it.time }
        ShelfSort.Added -> pinnedFirst.thenByDescending { it.addedAt }
        ShelfSort.Title, ShelfSort.Author -> {
            // 中文按拼音排列。分组用组名参与混排，缺失作者的书放在同一置顶层的末尾。
            val text = Collator.getInstance(Locale.CHINA).apply { strength = Collator.SECONDARY }
            val byName = if (sort == ShelfSort.Author) {
                pinnedFirst.thenBy { it is ShelfBookEntry && it.book.author.isBlank() }
                    .thenBy(text) { if (it is ShelfBookEntry) it.book.author.trim() else it.title.trim() }
            } else pinnedFirst
            byName.thenBy(text) { it.title.trim() }
        }
    }
}

/** 临时视图与阅读状态取交集，不写入用户分组。 */
internal enum class ShelfSmartFilter(val label: String) {
    All("不限"), Local("本地"), Remote("网络"), Ungrouped("未分组"), WithRemark("有备注"),
}

private fun Book.matchesSmartFilter(filter: ShelfSmartFilter, validGroups: Set<String>): Boolean = when (filter) {
    ShelfSmartFilter.All -> true
    ShelfSmartFilter.Local -> !remote
    ShelfSmartFilter.Remote -> remote
    ShelfSmartFilter.Ungrouped -> groupIds.none { it in validGroups }
    ShelfSmartFilter.WithRemark -> remark.isNotBlank()
}

/** 列表始终单列。网格未指定列数或旧数据无效时，沿用手机三列、宽屏五列。 */
internal fun shelfColumnCount(grid: Boolean, requested: Int, wide: Boolean): Int = when {
    !grid -> 1
    requested in 2..4 -> requested
    wide -> 5
    else -> 3
}

private fun Book.matchesShelfFilter(filter: String): Boolean = when (filter) {
    "reading" -> !finished && lastOpenedAt != null
    "unread" -> !finished && lastOpenedAt == null
    "finished" -> finished
    else -> true
}

/**
 * 从在架书目生成可见条目，始终置顶优先，同序值保留原顺序。
 * 组内、整理或智能筛选时每本书只列一次，避免跨组重复展示或批量选择。
 */
internal fun shelfEntries(
    books: List<Book>, groups: List<ShelfGroup>, filter: String, groupId: String?, managing: Boolean,
    sort: String = ShelfSort.Recent.key, smart: ShelfSmartFilter = ShelfSmartFilter.All,
): List<ShelfEntry> {
    val entries = if (groupId == null && !managing && smart == ShelfSmartFilter.All) {
        groupedShelfEntries(books, groups, filter)
    } else {
        val validGroups = if (smart == ShelfSmartFilter.Ungrouped) groups.mapTo(hashSetOf()) { it.id } else emptySet()
        books.mapNotNullTo(mutableListOf<ShelfEntry>()) { book ->
            val inScope = groupId == null || groupId in book.groupIds
            if (inScope && book.matchesShelfFilter(filter) && book.matchesSmartFilter(smart, validGroups)) {
                ShelfBookEntry(book)
            } else null
        }
    }
    entries.sortWith(shelfOrder(ShelfSort.fromKey(sort)))
    return entries
}

/** 按勾选顺序保留当前可见的单书 ID，每本书只参与一次批量操作。 */
internal fun visibleShelfSelection(entries: List<ShelfEntry>, selected: List<String>): List<String> {
    if (selected.isEmpty()) return emptyList()
    val visible = entries.mapNotNullTo(hashSetOf()) { (it as? ShelfBookEntry)?.key }
    return selected.filter { visible.remove(it) }
}

/** 根书架按有效成员关系分桶，不为每个文件夹重扫整座书架。 */
private fun groupedShelfEntries(books: List<Book>, groups: List<ShelfGroup>, filter: String): MutableList<ShelfEntry> {
    val folders = groups.associate { it.id to mutableListOf<Book>() }
    val loose = mutableListOf<ShelfBookEntry>()
    for (book in books) {
        var grouped = false
        // 同一本书可在多个组内，但重复的组引用不能重复计数，已删除的分组也不能藏书。
        for (id in book.groupIds.distinct()) {
            val members = folders[id] ?: continue
            members.add(book)
            grouped = true
        }
        if (!grouped && book.matchesShelfFilter(filter)) loose += ShelfBookEntry(book)
    }
    val entries = mutableListOf<ShelfEntry>()
    for (group in groups) {
        val all = folders.getValue(group.id)
        val matching = if (filter == "all") all else all.filter { it.matchesShelfFilter(filter) }
        if (filter != "all" && matching.isEmpty()) continue
        // 组内筛选不改变时间顺序。空组没有成员入架时间，沿用建组时间。
        entries += ShelfFolderEntry(
            group, matching,
            time = all.maxOfOrNull { it.lastOpenedAt ?: 0L } ?: 0L,
            addedAt = all.maxOfOrNull { it.addedAt } ?: group.createdAt,
        )
    }
    entries.addAll(loose)
    return entries
}

/** 续读不受当前筛选影响；都没读过时沿用书库中的第一本可读书。 */
internal fun resumeBook(books: List<Book>): Book? = books.asSequence()
    .filter { !it.finished && !it.metadataOnly && it.chapters.isNotEmpty() }
    .maxByOrNull { it.lastOpenedAt ?: Long.MIN_VALUE }
