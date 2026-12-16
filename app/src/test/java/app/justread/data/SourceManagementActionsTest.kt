package app.justread.data

import app.justread.domain.BookSource
import app.justread.domain.LibraryFile
import app.justread.domain.SourceCheckRecord
import app.justread.source.HealthVerdict
import app.justread.ui.screens.SourceListSort
import app.justread.ui.screens.sourceActionTargets
import app.justread.ui.screens.sourceDomain
import app.justread.ui.screens.sourceDisplayOrder
import app.justread.ui.screens.sourceSort
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class SourceManagementActionsTest {
    @get:Rule val folder = TemporaryFolder()
    private val a = BookSource("https://B.example/a", "B", rawJson = "{}")
    private val b = BookSource("http://b.example:8080/b", "A", rawJson = "{}")
    private val c = BookSource("https://a.example", "C", rawJson = "{}")
    private val file = LibraryFile(sources = listOf(a, b, c))
    private val failed = HealthVerdict("failed", "搜索", "失败", "搜索失效", 0)

    @Test fun displayPreferencesSurviveReopenAndSortWithinHostsOnly() {
        LibraryStore(folder.root).write(file.copy(sourceListSort = "name", sourceListGroupByDomain = true))
        val saved = LibraryStore(folder.root).read()!!
        assertEquals(SourceListSort.Name, saved.sourceSort())
        assertEquals(listOf(c, b, a), saved.sourceDisplayOrder())
        assertEquals(listOf(a, b, c), saved.sources)
        assertEquals("b.example", sourceDomain(a))
        assertEquals("bad id", sourceDomain(a.copy(url = "bad id")))
        assertEquals(SourceListSort.Manual, file.copy(sourceListSort = "unknown").sourceSort())
    }

    @Test fun movesResolveIdsWithTiesAndKeepSavedRowsInManualOrder() {
        fun names(move: SourceMove, anchor: String? = null) = file.moveSource(b.url, move, anchor).sources.map { it.name }
        assertEquals(listOf("A", "B", "C"), names(SourceMove.Top))
        assertEquals(listOf("A", "B", "C"), names(SourceMove.Up))
        assertEquals(listOf("B", "C", "A"), names(SourceMove.Down))
        assertEquals(listOf("B", "C", "A"), names(SourceMove.Bottom))
        assertEquals(listOf("A", "B", "C"), names(SourceMove.Before, a.url))
        assertEquals(listOf("B", "C", "A"), names(SourceMove.After, c.url))
        val moved = file.moveSource(a.url, SourceMove.Before, c.url)
        assertEquals(listOf(b.url, a.url, c.url), moved.sources.map { it.url })
        assertEquals(listOf(0, 1, 2), moved.sources.map { it.customOrder })
        assertSame(file, file.moveSource(a.url, SourceMove.Before, "deleted"))
        assertSame(file, file.moveSource(a.url, SourceMove.Up))
        assertSame(file, file.moveSource("deleted", SourceMove.Bottom))
    }

    @Test fun changesAffectOnlyVisibleSelectedDefinitionsAndPreserveOtherFields() {
        val old = a.copy(group = "故事，搜索失效", comment = "原注\n// Error: bad\n尾注", enabled = false)
        val current = file.copy(sources = listOf(old, b, c))
        val selected = sourceActionTargets(listOf(old, b), setOf(a.url, c.url))
        val added = current.changeSources(selected, SourceListChange.AddGroup("  新组 ")).first
        assertEquals(listOf(old.copy(group = "故事,搜索失效,新组"), b, c), added.sources)
        assertEquals(0, added.changeSources(added.sources.take(1), SourceListChange.AddGroup("新组")).second)
        assertEquals(0, added.changeSources(selected, SourceListChange.ClearInvalid).second)
        val removed = added.changeSources(added.sources.take(1), SourceListChange.RemoveGroup("故事")).first
        val clear = removed.changeSources(removed.sources.take(1), SourceListChange.ClearInvalid).first
        assertEquals(old.copy(group = "新组", comment = "原注\n尾注"), clear.sources.first())
        val hidden = clear.changeSources(clear.sources.take(1), SourceListChange.Explore(false)).first
        assertEquals(clear.sources.first().copy(enabledExplore = false), hidden.sources.first())
        assertFalse(hidden.sources.first().enabled)
        assertEquals(0, file.changeSources(emptyList(), SourceListChange.ClearInvalid).second)
        assertThrows(IllegalArgumentException::class.java) { file.changeSources(listOf(a), SourceListChange.AddGroup("校验超时")) }
        assertThrows(IllegalArgumentException::class.java) { file.changeSources(listOf(a), SourceListChange.AddGroup("a，b")) }
    }

    @Test fun onlyScheduledChecksAreCappedAndRotateByLastCheck() = runBlocking {
        val rows = (0..19).map { a.copy(url = "https://example.org/$it") }
        val record = SourceCheckRecord("id", rows.first().url, "B", 10, "passed", "", "", 0)
        val many = file.copy(sources = rows + b.copy(enabled = false), checkHistory = listOf(record))
        assertEquals(rows.slice(1..16), many.scheduledSources())
        val progress = mutableListOf<Int>()
        val results = runSourceChecks(many.sources + a, { many }, { failed }, { 42L }) { done -> progress.add(done) }
        assertEquals((1..21).toList(), progress)
        assertEquals(rows.toSet(), results.map { it.source }.toSet())
        val edited = many.copy(sources = listOf(rows[0].copy(searchUrl = "/new"), rows[1], rows[2].copy(enabled = false)))
        assertEquals(listOf(rows[1]), edited.currentChecks(results).map { it.source })
    }

    @Test fun cancellationInterruptsBoundedWorkersAndStopsFurtherRequests() = runBlocking {
        val many = file.copy(sources = (1..40).map { a.copy(url = "https://example.org/$it") })
        val started = AtomicInteger()
        val ready = CompletableDeferred<Unit>()
        val gate = CountDownLatch(1)
        val job = launch {
            runSourceChecks(many.sources, { many }, {
                if (started.incrementAndGet() == 4) ready.complete(Unit)
                gate.await()
                failed
            }, { 0L }) { error("Cancelled checks cannot report completion") }
        }
        try {
            withTimeout(5000) { ready.await(); job.cancelAndJoin() }
            assertEquals(4, started.get())
        } finally {
            gate.countDown()
        }
    }
}
