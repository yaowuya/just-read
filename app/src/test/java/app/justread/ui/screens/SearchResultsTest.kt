package app.justread.ui.screens

import app.justread.data.SearchPage
import app.justread.domain.Book
import app.justread.source.SearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 验证搜索页实际展示的书目、打开的版本和详情可用的换源候选。 */
class SearchResultsTest {
    private val first = SearchHit("source-a", "同名书源", "山海", "林舟", "book-1")
    private val second = first.copy(sourceUrl = "source-b")
    private val other = first.copy(name = "山海续篇", author = "Alice", bookUrl = "book-2")
    private val merged = mergeSearchHits(listOf(first, other, second), "山海")

    @Test fun draftMatchesPrivateRemarksOnlyLocallyAndHonorsExactSearch() {
        val book = Book("one", first.name, first.author, remark = "  我的 Top 3  ")
        assertTrue(book.matchesLocalSearch("  top ", exact = false))
        assertFalse(book.matchesLocalSearch("top", exact = true))
        assertTrue(book.matchesLocalSearch("我的 TOP 3", exact = true))
        assertTrue(book.matchesLocalSearch("林舟", exact = true))
        assertTrue(book.matchesLocalSearch("山", exact = false))
        assertFalse(book.matchesLocalSearch(" ", exact = false))
        assertTrue(searchResultGroups(merged, filter = "我的 Top 3").isEmpty())
    }

    @Test fun groupingOpensEachSourcesVersionEvenWhenNamesAndBookAddressesCoincide() {
        val groups = searchResultGroups(merged, bySource = true)
        assertEquals(listOf("source-a", "source-b"), groups.keys.toList())
        val a = groups.getValue("source-a")
        val b = groups.getValue("source-b").single()
        assertEquals(listOf(first, other), a.map { it.hit })
        assertEquals(second, b.hit)
        assertEquals(listOf(first, second), b.candidates)
        assertNotEquals(a.first().resultKey, b.resultKey)

        val original = searchResultGroups(merged).getValue(null)
        assertEquals(listOf(first, other), original.map { it.hit })
        assertEquals(listOf(first, second), original.first().candidates)
    }

    @Test fun exactSearchChecksEachVersionAndStillRetainsTheAlternates() {
        val alias = second.copy(name = "山与海")
        for (versions in listOf(listOf(first, alias), listOf(alias, first))) {
            for (grouped in listOf(false, true)) {
                val result = searchResultGroups(listOf(versions), bySource = grouped, exactWord = "山海")
                val book = result.values.single().single()
                assertEquals(first, book.hit)
                assertEquals(versions, book.candidates)
                assertTrue(searchResultGroups(listOf(versions), bySource = grouped, filter = "与海", exactWord = "山海").isEmpty())
            }
        }
    }

    @Test fun resultFilterMatchesOnlyTitleOrAuthorAndOmitsEmptyGroups() {
        val alias = second.copy(name = "山与海", intro = "海风")
        val hits = mergeSearchHits(listOf(first, alias, other), "山海")
        val authorMatch = searchResultGroups(hits, bySource = true, filter = "  aLi ")
        assertEquals(listOf("source-a"), authorMatch.keys.toList())
        assertEquals(other, authorMatch.values.single().single().hit)
        assertEquals(alias, searchResultGroups(hits, filter = "与海").values.single().single().hit)
        assertEquals(2, searchResultGroups(hits, filter = " ").values.single().size)
        assertEquals(0, searchResultGroups(hits, filter = "海风").size)
    }

    @Test fun emptyFilteredViewKeepsEarlierVersionsThroughResumeAndPagination() {
        val scope = setOf(first.sourceUrl, second.sourceUrl)
        val page = SearchPage(scope, emptyList())
        val early = page.record(first.sourceUrl, Result.success(listOf(first)), 0).orEmpty()
        fun filtered(hits: List<SearchHit>) = searchResultGroups(mergeSearchHits(hits, "山海"), bySource = true, filter = "续篇")
        assertTrue(filtered(early).isEmpty())
        assertEquals(setOf(second.sourceUrl), page.remaining)
        page.restrictTo(scope)
        val resumed = page.record(second.sourceUrl, Result.success(listOf(second)), 1).orEmpty()
        assertTrue(filtered(resumed).isEmpty())

        val next = SearchPage(scope, resumed)
        val appended = next.record(first.sourceUrl, Result.success(listOf(other)), 2).orEmpty()
        assertEquals(other, filtered(appended).values.single().single().hit)
        assertEquals(listOf(first, second), searchResultGroups(mergeSearchHits(appended, "山海")).values.single().first().candidates)
    }

    @Test fun hidingSavedBooksRespectsTheDisplayedUnitAndDoesNotDiscardSourceCandidates() {
        val saved = setOf(second.sourceUrl to second.bookUrl)
        val books = searchResultGroups(merged, hidden = saved).values.single()
        assertEquals(listOf(other), books.map { it.hit })

        val groups = searchResultGroups(merged, bySource = true, hidden = saved)
        assertEquals(listOf("source-a"), groups.keys.toList())
        assertEquals(listOf(first, other), groups.values.single().map { it.hit })
        assertEquals(listOf(first, second), groups.values.single().first().candidates)
        assertEquals(0, searchResultGroups(merged, filter = "林舟", hidden = saved).size)
        assertEquals(2, searchResultGroups(merged).values.single().size)
    }
}
