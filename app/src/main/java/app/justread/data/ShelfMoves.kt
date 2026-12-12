package app.justread.data

import app.justread.domain.LibraryFile

/** Unlike toggling one membership, moving replaces the memberships for the selected books. */
internal fun LibraryFile.moveBooks(ids: Set<String>, groupId: String?): LibraryFile {
    check(groupId == null || groups.any { it.id == groupId }) { "这个分组已经不存在。" }
    check(books.count { it.inShelf && it.id in ids } == ids.size) { "部分书已经移出书架，请重新选择。" }
    val membership = listOfNotNull(groupId)
    return copy(books = books.map { if (it.id in ids) it.copy(groupIds = membership) else it })
}

internal fun LibraryFile.shiftGroup(id: String, step: Int): LibraryFile {
    require(step == 1 || step == -1)
    val index = groups.indexOfFirst { it.id == id }
    if (index < 0 || index + step !in groups.indices) return this
    return copy(groups = groups.toMutableList().apply { add(index + step, removeAt(index)) })
}
