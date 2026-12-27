package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.ShelfGroup

/** 书架按置顶和最近阅读混排；同一时间的条目保留原顺序。 */
internal sealed interface ShelfEntry {
    val key: String
    val time: Long
    val pinned: Boolean
}

internal data class ShelfFolderEntry(val group: ShelfGroup, val members: List<Book>, override val time: Long) : ShelfEntry {
    override val key: String get() = "group:${group.id}"
    override val pinned: Boolean get() = false
}

internal data class ShelfBookEntry(val book: Book) : ShelfEntry {
    override val key: String get() = book.id
    override val time: Long get() = book.lastOpenedAt ?: 0L
    override val pinned: Boolean get() = book.pinned
}

private val shelfOrder = compareByDescending<ShelfEntry> { it.pinned }.thenByDescending { it.time }

private fun Book.matchesShelfFilter(filter: String): Boolean = when (filter) {
    "reading" -> !finished && lastOpenedAt != null
    "unread" -> !finished && lastOpenedAt == null
    "finished" -> finished
    else -> true
}

/**
 * 从在架书目生成当前网格。组内和整理态只返回书，方便全选限定在当前结果；
 * 根书架按有效成员关系分桶，不为每个文件夹重扫整座书架。
 */
internal fun shelfEntries(
    books: List<Book>, groups: List<ShelfGroup>, filter: String, groupId: String?, managing: Boolean,
): List<ShelfEntry> {
    if (groupId != null || managing) {
        return books.mapNotNull { book ->
            if ((groupId == null || groupId in book.groupIds) && book.matchesShelfFilter(filter)) ShelfBookEntry(book)
            else null
        }.sortedWith(shelfOrder)
    }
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
        // 筛选只改变成员数与拼贴封面，不改变文件夹排序依据。并列时文件夹排在散书前。
        entries += ShelfFolderEntry(group, matching, all.maxOfOrNull { it.lastOpenedAt ?: 0L } ?: 0L)
    }
    entries.addAll(loose)
    entries.sortWith(shelfOrder)
    return entries
}

/** 续读不受当前筛选影响；都没读过时沿用书库中的第一本可读书。 */
internal fun resumeBook(books: List<Book>): Book? = books.asSequence()
    .filter { !it.finished && !it.metadataOnly && it.chapters.isNotEmpty() }
    .maxByOrNull { it.lastOpenedAt ?: Long.MIN_VALUE }
