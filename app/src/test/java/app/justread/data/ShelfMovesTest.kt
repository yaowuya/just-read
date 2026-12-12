package app.justread.data

import app.justread.domain.*
import org.junit.Assert.*
import org.junit.Test

class ShelfMovesTest {
    private val a = Book("a", "书甲", "作者", groupIds = listOf("first"), pinned = true)
    private val b = a.copy(id = "b", title = "书乙")
    private val file = LibraryFile(books = listOf(a,b), groups = listOf(ShelfGroup("first", "第一组", 1), ShelfGroup("next", "第二组", 2)))
    @Test fun movingBooksReplacesOnlyTheSelectedMembership() {
        val moved = file.moveBooks(setOf("a"), "next")
        assertEquals(listOf(a.copy(groupIds = listOf("next")), b), moved.books)
        assertEquals(listOf(a.copy(groupIds = emptyList()), b.copy(groupIds = emptyList())), moved.moveBooks(setOf("a", "b"), null).books)
        assertThrows(IllegalStateException::class.java) { file.moveBooks(setOf("a"), "missing") }
        assertThrows(IllegalStateException::class.java) { file.moveBooks(setOf("a", "absent"), "first") }
    }
    @Test fun changingGroupOrderNeverChangesBookMembership() {
        assertEquals(file.copy(groups = file.groups.reversed()), file.shiftGroup("next", -1))
        assertEquals(file, file.shiftGroup("first", -1))
    }
}
