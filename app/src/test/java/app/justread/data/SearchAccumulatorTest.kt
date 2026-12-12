package app.justread.data

import app.justread.source.SearchHit
import org.junit.Assert.*
import org.junit.Test

class SearchAccumulatorTest {
    private val hit = SearchHit("s", "来源", "标题", "作者", "url")

    @Test fun firstHitIsImmediateBurstIsBatchedAndLastUpdateCannotBeLost() {
        val buffer = SearchAccumulator(emptyList())
        assertEquals(listOf(hit), buffer.add(listOf(hit), 0L))
        val other = hit.copy(bookUrl = "new")
        assertNull(buffer.add(listOf(other), 10L))
        assertEquals(listOf(hit, other), buffer.add(emptyList(), 12L, finished = true))
    }

    @Test fun appendKeepsPriorOrderAndDistinctSourceUrlPairs() {
        val buffer = SearchAccumulator(listOf(hit))
        val other = hit.copy(sourceUrl = "t")
        assertNull(buffer.add(listOf(hit.copy(name = "alias")), 1L))
        assertEquals(listOf(hit, other), buffer.add(listOf(other, other), 2L))
        val third = hit.copy(bookUrl = "third")
        assertNull(buffer.add(listOf(third), 3L))
        assertEquals(listOf(hit, other, third), buffer.add(emptyList(), 201L))
    }
}
