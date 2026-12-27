package app.justread.ui

import app.justread.source.SearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorePagingTest {
    private val first = SearchHit("s", "站点", "甲", "作者", "1")
    private val second = first.copy(name = "乙", bookUrl = "2")

    @Test fun categorySnapshotCannotBeReusedAfterSourceOrTemplateChanges() {
        val source = app.justread.domain.BookSource("https://example.org", "源", exploreUrl = "page={{page}}", rawJson = "{}")
        assertTrue(source.canReuseExplore(listOf(source)))
        assertFalse(source.canReuseExplore(emptyList()))
        assertFalse(source.canReuseExplore(listOf(source.copy(exploreUrl = ""))))
        assertFalse(source.canReuseExplore(listOf(source.copy(enabledExplore = false))))
        assertFalse(source.canReuseExplore(listOf(source.copy(rawJson = "changed"))))
        assertEquals(2, ExplorePage().receive(2, listOf(second), append = false).number)
    }

    @Test fun jumpingReplacesPageButAppendingDeduplicatesAndEmptyJumpPreservesCurrent() {
        val page = ExplorePage(1, listOf(first))
        val jump = page.receive(8, listOf(second, second), append = false)
        assertEquals(listOf(second), jump.hits)
        assertEquals(8, jump.number)
        assertEquals(jump, jump.receive(9, emptyList(), append = false))
        val appended = jump.receive(9, listOf(second, first), append = true)
        assertEquals(listOf(second, first), appended.hits)
        assertTrue(appended.more)
        val end = appended.receive(10, listOf(first), append = true)
        assertFalse(end.more)
        assertEquals(9, end.number)
        assertTrue(end.receive(1, listOf(first), append = false).more)
    }
}
