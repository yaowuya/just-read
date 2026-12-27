package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.ShelfGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShelfProjectionTest {
    private val groups = listOf("a", "b", "empty").map { ShelfGroup(it, it, 0) }
    private fun book(id: String, opened: Long? = null, vararg folders: String) = Book(
        id = id, title = id, author = "", lastOpenedAt = opened, groupIds = folders.toList(),
        chapters = listOf(ChapterMeta(id, "第一章")),
    )

    private val books = listOf(
        book("loose", 7, "deleted"), book("multi", null, "a", "b", "a"),
        book("read", 7, "a").copy(finished = true), book("fresh", 5, "b"),
        book("pin", 1).copy(pinned = true), book("tied", 7), book("new"),
    )

    @Test fun foldersAndBooksUseStableOrderAndIgnoreStaleMemberships() {
        val entries = shelfEntries(books, groups, "all", null, managing = false)
        assertEquals(listOf("pin", "group:a", "loose", "tied", "group:b", "group:empty", "new"), entries.map { it.key })
        val folders = entries.filterIsInstance<ShelfFolderEntry>()
        assertEquals(listOf(listOf("multi", "read"), listOf("multi", "fresh"), emptyList<String>()),
            folders.map { it.members.map(Book::id) })
    }

    @Test fun filtersHideEmptyGroupsButKeepTheLastTimeOfAllTheirMembers() {
        fun filtered(filter: String) = shelfEntries(books, groups, filter, null, managing = false)
        assertEquals(listOf("pin", "loose", "tied", "group:b"), filtered("reading").map { it.key })
        assertEquals(listOf("group:a"), filtered("finished").map { it.key })
        val unread = filtered("unread")
        assertEquals(listOf("group:a", "group:b", "new"), unread.map { it.key })
        assertEquals(7L, unread.first().time)
        assertEquals(listOf("multi"), (unread.first() as ShelfFolderEntry).members.map(Book::id))
    }

    @Test fun managementAndGroupScopesOnlyEmitSelectableBookIds() {
        val group = shelfEntries(books, groups, "all", "a", managing = false)
        assertEquals(listOf("read", "multi"), group.map { it.key })
        assertEquals(group, shelfEntries(books, groups, "all", "a", managing = true))
        assertEquals(listOf("multi", "new"), shelfEntries(books, groups, "unread", null, managing = true).map { it.key })
        assertEquals(listOf("pin", "loose", "read", "tied", "fresh", "multi", "new"),
            shelfEntries(books, groups, "all", null, managing = true).map { it.key })
    }

    @Test fun resumeUsesTheLastReadableBookRegardlessOfShelfFilter() {
        val skipped = listOf(book("meta", 30).copy(metadataOnly = true), book("empty", 50).copy(chapters = emptyList()),
            book("done", 70).copy(finished = true))
        assertNull(resumeBook(skipped))
        assertEquals("loose", resumeBook(skipped + books)?.id)
        assertEquals("first", resumeBook(skipped + listOf(book("first"), book("second")))?.id)
    }

    @Test fun assigningBooksToManyFoldersDoesNotRescanTheLibraryForEveryGroup() {
        val manyGroups = List(100) { ShelfGroup("$it", "组$it", 0) }
        val data = List(1_000) { book("$it", it.toLong(), "${it % manyGroups.size}") }
        var visits = 0
        val counted = object : AbstractList<Book>() {
            override val size = data.size
            override fun get(index: Int): Book = data[index].also { visits++ }
        }
        val entries = shelfEntries(counted, manyGroups, "all", null, managing = false)
        assertEquals(100, entries.size)
        assertEquals(data.size, visits)
        assertEquals(10, (entries.first() as ShelfFolderEntry).members.size)
    }
}
