package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.ShelfGroup
import org.junit.Assert.assertEquals
import org.junit.Test

/** 从书架可见的条目验证排序、筛选与布局偏好。 */
class ShelfPreferencesTest {
    private val groups = listOf(ShelfGroup("a", "白露", 1), ShelfGroup("b", "冬至", 2))

    @Test fun pinnedBooksLeadEveryOrderAndTiesKeepLibraryOrder() {
        val books = listOf(
            Book("late", "早春", "李", addedAt = 10, lastOpenedAt = 80),
            Book("first", "安宁", "王", addedAt = 30),
            Book("same", "安宁", "王", addedAt = 30),
            Book("other", "左右", "李", addedAt = 20, lastOpenedAt = 90),
            Book("unknown", "白露", " ", addedAt = 15),
            Book("pin", "最后", "周", pinned = true),
        )
        fun keys(order: String) = shelfEntries(books, emptyList(), "all", null, false, sort = order).map { it.key }

        assertEquals(listOf("pin", "other", "late", "first", "same", "unknown"), keys("recent"))
        assertEquals(keys("recent"), keys("unrecognized"))
        assertEquals(listOf("pin", "first", "same", "other", "unknown", "late"), keys("added"))
        assertEquals(listOf("pin", "first", "same", "unknown", "late", "other"), keys("title"))
        assertEquals(listOf("pin", "late", "other", "first", "same", "unknown"), keys("author"))
    }

    @Test fun foldersUseTheirNamesAndMostRecentAdditionEvenWhenItIsFilteredOut() {
        val books = listOf(
            Book("loose", "安宁", "王", addedAt = 30),
            Book("old", "冬风", "张", addedAt = 10, groupIds = listOf("a")),
            Book("new", "安稳", "李", addedAt = 40, groupIds = listOf("a"), finished = true),
            Book("pin", "夏日", "周", pinned = true, groupIds = listOf("a")),
        )
        val unread = shelfEntries(books, groups, "unread", null, false, sort = "added")
        assertEquals(listOf("group:a", "loose"), unread.map { it.key })
        assertEquals(listOf("old", "pin"), (unread.first() as ShelfFolderEntry).members.map(Book::id))
        val root = shelfEntries(books, groups, "all", null, false, sort = "title")
        assertEquals(listOf("loose", "group:a", "group:b"), root.map { it.key })
        val group = shelfEntries(books, groups, "all", "a", false, sort = "author")
        assertEquals(listOf("pin", "new", "old"), group.map { it.key })
        assertEquals(group, shelfEntries(books, groups, "all", "a", true, sort = "author"))
    }

    @Test fun smartResultsIntersectStatusAndListEachBookOnceAcrossGroups() {
        val books = listOf(
            Book("both", "春", "", groupIds = listOf("a", "b", "a"), sourceId = "source", remark = "重读"),
            Book("reading", "夏", "", url = "https://example.invalid/book", lastOpenedAt = 10),
            Book("stale", "秋", "", groupIds = listOf("deleted"), remark = " \n"),
            Book("done", "冬", "", groupIds = listOf("a"), archiveKey = "local", url = "file", finished = true),
        )
        fun keys(smart: ShelfSmartFilter, status: String = "all", group: String? = null, managing: Boolean = false) =
            shelfEntries(books, groups, status, group, managing, smart = smart).map { it.key }

        assertEquals(listOf("reading", "both"), keys(ShelfSmartFilter.Remote))
        val sorted = shelfEntries(books, groups, "all", null, true, sort = "title", smart = ShelfSmartFilter.Remote)
        assertEquals(listOf("both", "reading"), sorted.map { it.key })
        assertEquals(listOf("both"), keys(ShelfSmartFilter.Remote, "unread", managing = true))
        assertEquals(listOf("reading"), keys(ShelfSmartFilter.Remote, "reading"))
        assertEquals(listOf("stale", "done"), keys(ShelfSmartFilter.Local))
        assertEquals(listOf("done"), keys(ShelfSmartFilter.Local, "finished", "a"))
        assertEquals(emptyList<String>(), keys(ShelfSmartFilter.Local, "finished", "b"))
        assertEquals(listOf("reading", "stale"), keys(ShelfSmartFilter.Ungrouped))
        assertEquals(listOf("both"), keys(ShelfSmartFilter.WithRemark))
        assertEquals(listOf("reading", "group:a", "group:b", "stale"), keys(ShelfSmartFilter.All))
    }

    /** 撤销移出分组后，未分组视图只保留仍可见的勾选，书再次出现时也不自动选回。 */
    @Test fun undoingGroupRemovalDropsHiddenBooksFromTheUngroupedSelection() {
        val grouped = Book("moved", "春", "", groupIds = listOf("a"))
        val other = Book("other", "夏", "")
        val unselected = Book("unselected", "秋", "")
        fun ungrouped(book: Book) = shelfEntries(
            listOf(book, other, unselected), groups, "all", null, managing = true, smart = ShelfSmartFilter.Ungrouped,
        )

        val beforeUndo = ungrouped(grouped.copy(groupIds = emptyList()))
        val selected = visibleShelfSelection(beforeUndo, listOf("other", "moved", "other"))
        assertEquals(listOf("other", "moved"), selected)

        val afterUndo = ungrouped(grouped)
        assertEquals(emptyList<String>(), visibleShelfSelection(afterUndo, listOf("moved")))
        val remaining = visibleShelfSelection(afterUndo, selected)
        assertEquals(listOf("other"), remaining)
        assertEquals(listOf("other"), visibleShelfSelection(beforeUndo, remaining))
    }

    @Test fun automaticColumnsAdaptToWidthAndListModeIgnoresGridPreferences() {
        assertEquals(3, shelfColumnCount(grid = true, requested = 0, wide = false))
        assertEquals(5, shelfColumnCount(grid = true, requested = 0, wide = true))
        assertEquals(3, shelfColumnCount(grid = true, requested = 1, wide = false))
        assertEquals(5, shelfColumnCount(grid = true, requested = 9, wide = true))
        for (columns in 2..4) {
            assertEquals(columns, shelfColumnCount(grid = true, requested = columns, wide = false))
            assertEquals(columns, shelfColumnCount(grid = true, requested = columns, wide = true))
            assertEquals(1, shelfColumnCount(grid = false, requested = columns, wide = true))
        }
    }
}
