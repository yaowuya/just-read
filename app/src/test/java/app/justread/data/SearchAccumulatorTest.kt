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

    @Test fun resumeOnlyVisitsUnfinishedTargetsIncludingWhenEarlierSitesReturnedNoBooks() {
        val run = SearchPage(setOf("empty", "failed", "s", "waiting"), emptyList())
        run.record("empty", Result.success(emptyList()), 0)
        run.record("failed", Result.failure(IllegalStateException("timeout")), 10)
        assertEquals(listOf(hit), run.record("s", Result.success(listOf(hit)), 20))
        assertEquals(setOf("waiting"), run.remaining)
        assertEquals(3, run.progress.done)
        assertEquals(1, run.progress.failures)
        assertNull(run.record("failed", Result.success(listOf(hit.copy(name = "stale"))), 100))
        val last = hit.copy(sourceUrl = "waiting")
        assertEquals(listOf(hit, last), run.record("waiting", Result.success(listOf(last)), 110))
        assertTrue(run.remaining.isEmpty())
        assertEquals(4, run.progress.total)
        assertEquals(4, run.progress.done)
    }

    @Test fun pauseFlushesBufferedHitsWithoutReplayingFinishedSources() {
        val run = SearchPage(setOf("a", "b", "c"), emptyList())
        val a = hit.copy(sourceUrl = "a")
        val b = hit.copy(sourceUrl = "b")
        assertEquals(listOf(a), run.record("a", Result.success(listOf(a)), 0))
        assertNull(run.record("b", Result.success(listOf(b)), 1))
        assertEquals(listOf(a, b), run.flush())
        assertEquals(setOf("c"), run.remaining)
        run.restrictTo(setOf("a", "b", "new"))
        assertTrue(run.remaining.isEmpty())
        assertEquals(2, run.progress.total)
        assertNull(run.record("c", Result.success(listOf(hit)), 1000))
    }

    @Test fun pausedResultsFromTwoSourcesOfOneTitleMergeWithoutLosingEitherVersion() {
        val run = SearchPage(setOf("s", "t"), emptyList())
        val other = hit.copy(sourceUrl = "t", sourceName = "第二个版本")
        val first = run.record("s", Result.success(listOf(hit)), 0)
        assertEquals(listOf(hit), first)
        assertEquals(setOf("t"), run.remaining)
        run.restrictTo(setOf("s", "t", "other"))
        val all = run.record("t", Result.success(listOf(other)), 5).orEmpty()
        assertEquals(listOf(listOf(hit, other)), app.justread.ui.screens.mergeSearchHits(all, hit.name))
        assertEquals(2, run.progress.done)
    }

    @Test fun resumedAppendCountsBooksFoundBeforePausing() {
        val page = SearchPage(setOf("s", "t"), listOf(hit))
        val added = hit.copy(bookUrl = "page2")
        assertEquals(listOf(hit, added), page.record("s", Result.success(listOf(added)), 0))
        page.flush()
        page.restrictTo(setOf("s", "t"))
        page.record("t", Result.success(emptyList()), 50)
        assertTrue(page.remaining.isEmpty())
        assertFalse(page.completedWithoutNewHits)
    }

    @Test fun onlyACompleteSuccessfulPageOfDuplicatesOrEmptyResultsIsExhausted() {
        val page = SearchPage(setOf("s", "t"), listOf(hit))
        page.record("s", Result.success(listOf(hit)), 0)
        assertFalse(page.completedWithoutNewHits)
        page.record("t", Result.success(emptyList()), 10)
        assertTrue(page.completedWithoutNewHits)

        val failed = SearchPage(setOf("s"), listOf(hit))
        failed.record("s", Result.failure(IllegalStateException("timeout")), 0)
        assertFalse(failed.completedWithoutNewHits)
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
