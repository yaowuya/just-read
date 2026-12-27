package app.justread.ui

import app.justread.data.Candidate
import app.justread.data.SourceCandidateCache
import app.justread.data.SourceChange
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChapterMeta
import app.justread.domain.ChangeSourceSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 用可控回调检查换源面板看到的候选、进度、错误和缓存。 */
@OptIn(ExperimentalCoroutinesApi::class)
class SourceChangeSessionTest {
    @get:Rule val temp = TemporaryFolder()
    private val book = Book("b", "书", "作者")

    private fun url(name: String) = "https://$name.test"

    private fun source(name: String) = BookSource(url(name), name, rawJson = "{}")

    private fun request(vararg names: String, single: Boolean = true) = ChangeRequest(
        listOf(book.id), names.mapTo(linkedSetOf(), ::url), ChangeSourceSettings(), single, book.title.takeIf { single },
    )

    private fun candidate(name: String) = Candidate(source(name), Book("c-$name", "书", "作者"))

    private fun change(vararg names: String, failures: Int = 0) =
        SourceChange(book, names.map(::candidate), failures)

    @Test fun resumedUpdateMergesCandidatesAndFailures() {
        val merged = mergeResumedUpdate(change("old", failures = 1), priorFailures = 1, change("new", failures = 2))

        assertEquals(listOf("new", "old"), merged.candidates.map { it.source.name })
        assertEquals(3, merged.failures)
    }

    @Test fun resumedResultKeepsCandidatesFoundBeforePause() {
        val merged = mergeResumedResult(
            listOf(change("old", failures = 1)),
            priorFailures = 1,
            listOf(change("new", failures = 2)),
        )

        assertEquals(listOf("new", "old"), merged.single().candidates.map { it.source.name })
        assertEquals(3, merged.single().failures)
    }

    @Test fun resumedMergeDeduplicatesBySource() {
        val merged = mergeResumedUpdate(change("same"), priorFailures = 0, change("same"))

        assertEquals(1, merged.candidates.size)
    }

    @Test fun lateCallbacksAndFinallyCannotMutateTheResumedRun() = runTest {
        val search = request("old", "offline", "new")
        val oldMayReturn = CompletableDeferred<Unit>()
        val resumedMayReturn = CompletableDeferred<Unit>()
        var attempt = 0
        val session = SourceChangeSession(this) { input, skip, progress, onPreview, onSourceDone ->
            assertSame(search, input)
            if (attempt++ == 0) {
                assertTrue(skip.isEmpty())
                onSourceDone(url("old"), false)
                onPreview(change("old"))
                onSourceDone(url("offline"), true)
                progress("1/1 · 书 · 书源 2/3")
                // 模拟已经在途的回调和取消后才返回的结果。
                withContext(NonCancellable) {
                    oldMayReturn.await()
                    onSourceDone(url("new"), true)
                    onPreview(change("stale", failures = 2))
                    progress("旧任务")
                    listOf(change("stale", failures = 2))
                }
            } else {
                assertEquals(setOf(url("old"), url("offline")), skip)
                resumedMayReturn.await()
                onSourceDone(url("new"), false)
                onPreview(change("new"))
                progress("1/1 · 书 · 书源 1/1")
                listOf(change("new"))
            }
        }

        try {
            session.start(search)
            runCurrent()
            session.stop()
            assertTrue(session.stopped)
            assertEquals(2, session.progressDone)
            assertEquals(1, session.failedSources)

            assertTrue(session.resume())
            runCurrent()
            val resumedStatus = session.status
            oldMayReturn.complete(Unit)
            runCurrent()

            assertTrue(session.searching)
            assertFalse(session.stopped)
            assertNull(session.preview)
            assertNull(session.searchError)
            assertEquals(listOf(change("old")), session.partial)
            assertEquals(resumedStatus, session.status)
            assertEquals(2, session.progressDone)
            assertEquals(1, session.failedSources)

            resumedMayReturn.complete(Unit)
            runCurrent()

            assertFalse(session.searching)
            assertEquals(listOf(change("new", "old", failures = 1)), session.preview)
            assertEquals(3, session.progressDone)
            assertEquals(3, session.progressTotal)
            assertEquals(1, session.failedSources)
        } finally {
            oldMayReturn.complete(Unit)
            resumedMayReturn.complete(Unit)
        }
    }

    @Test fun clearWhileActiveDiscardsLateCompletionAndDoesNotCache() = runTest {
        val search = request("late")
        val mayReturn = CompletableDeferred<Unit>()
        val session = SourceChangeSession(this) { _, _, progress, onPreview, onSourceDone ->
            withContext(NonCancellable) {
                mayReturn.await()
                onSourceDone(url("late"), false)
                onPreview(change("late"))
                progress("1/1 · 书 · 书源 1/1")
                listOf(change("late"))
            }
        }

        session.start(search)
        runCurrent()
        session.clear()
        mayReturn.complete(Unit)
        runCurrent()

        assertNull(session.request)
        assertNull(session.preview)
        assertNull(session.searchError)
        assertTrue(session.partial.isEmpty())
        assertTrue(session.status.isEmpty())
        assertFalse(session.searching)
        assertEquals(0, session.progressDone)
        assertEquals(0, session.failedSources)
        assertFalse(session.restore(search))
    }

    @Test fun allScannedSourcesFailingAcrossResumeIsTerminalEvenWithDisabledSources() = runTest {
        val search = request("first", "second", "disabled")
        val mayFinish = CompletableDeferred<Unit>()
        val session = SourceChangeSession(this) { _, skip, progress, _, onSourceDone ->
            if (skip.isEmpty()) {
                onSourceDone(url("first"), true)
                progress("1/1 · 书 · 书源 1/3")
                awaitCancellation()
            }
            assertEquals(setOf(url("first")), skip)
            onSourceDone(url("second"), true)
            // 第三个来源在续扫时已停用，不会报告完成。
            progress("1/1 · 书 · 书源 1/1")
            mayFinish.await()
            listOf(change(failures = 1))
        }

        session.start(search)
        runCurrent()
        assertEquals(1, session.failedSources)
        assertNull(session.searchError)
        assertTrue(session.partial.isEmpty())
        session.stop()
        assertTrue(session.resume())
        runCurrent()
        assertEquals(2, session.progressDone)
        assertEquals(2, session.progressTotal)
        mayFinish.complete(Unit)
        runCurrent()

        assertFalse(session.searching)
        assertEquals(2, session.failedSources)
        assertNotNull(session.searchError)
        assertNull(session.preview)
        assertFalse(session.restore(search))
    }

    @Test fun successfulNoHitSourcePreventsAllFailedErrorAndCompletedScanCanBeRestored() = runTest {
        val search = request("offline", "empty")
        val mayFinish = CompletableDeferred<Unit>()
        val session = SourceChangeSession(this) { _, _, _, _, onSourceDone ->
            onSourceDone(url("offline"), true)
            mayFinish.await()
            onSourceDone(url("empty"), false)
            listOf(change(failures = 1))
        }

        session.start(search)
        runCurrent()
        assertTrue(session.searching)
        assertEquals(1, session.failedSources)
        assertTrue(session.partial.isEmpty())
        mayFinish.complete(Unit)
        runCurrent()

        assertNull(session.searchError)
        assertEquals(listOf(change(failures = 1)), session.preview)
        assertTrue(session.restore(search))
        assertTrue(session.fromCache)
        assertEquals(1, session.failedSources)
    }

    @Test fun terminalExceptionKeepsDeliveredCandidatesWithoutCachingAnAbortedScan() = runTest {
        val search = request("found", "offline")
        val session = SourceChangeSession(this) { _, _, _, onPreview, onSourceDone ->
            onSourceDone(url("found"), false)
            onPreview(change("found"))
            onSourceDone(url("offline"), true)
            error("查找意外中断")
        }

        session.start(search)
        runCurrent()

        assertFalse(session.searching)
        assertEquals("查找意外中断", session.searchError)
        assertEquals(listOf(change("found")), session.partial)
        assertEquals(1, session.failedSources)
        assertNull(session.preview)
        assertFalse(session.restore(search))
    }

    @Test fun pausedRefreshDoesNotReplaceCompletedCache() = runTest {
        val search = request("old", "fresh")
        var refresh = false
        val session = SourceChangeSession(this) { _, _, _, onPreview, onSourceDone ->
            if (refresh) {
                onSourceDone(url("fresh"), false)
                onPreview(change("fresh"))
                awaitCancellation()
            }
            onSourceDone(url("old"), false)
            onSourceDone(url("fresh"), false)
            listOf(change("old"))
        }

        session.start(search)
        runCurrent()
        refresh = true
        session.start(search)
        runCurrent()
        session.stop()
        assertEquals(listOf(change("fresh")), session.partial)

        assertTrue(session.restore(search))
        assertEquals(listOf(change("old")), session.preview)
    }

    @Test fun openingTheSameBookAtAnotherChapterReusesCompletedCandidates() = runTest {
        val search = request("alternate")
        val anotherChapter = book.copy(chapterIndex = 1, chapters = listOf(ChapterMeta("1", "第一章"), ChapterMeta("2", "第二章")))
        var scans = 0
        val session = SourceChangeSession(this) { _, _, _, _, onSourceDone ->
            scans++
            onSourceDone(url("alternate"), false)
            listOf(change("alternate"))
        }

        session.start(search)
        runCurrent()
        session.clear()

        assertTrue(session.restore(search.copy(resetPosition = true), anotherChapter))
        assertTrue(session.fromCache)
        assertEquals(anotherChapter, session.preview?.single()?.book)
        assertEquals(listOf("alternate"), session.preview?.single()?.candidates?.map { it.source.name })
        assertEquals(1, scans)
    }

    @Test fun allSourceCacheKeepsOnlyStillEligibleAlternativesAfterSwitch() = runTest {
        val search = request("chosen", "remaining", "disabled").copy(allSources = true)
        val session = SourceChangeSession(this) { _, _, _, _, onSourceDone ->
            search.sources.forEach { onSourceDone(it, false) }
            listOf(change("chosen", "remaining", "disabled"))
        }

        session.start(search)
        runCurrent()
        session.clear()
        val current = book.copy(sourceId = url("chosen"))

        assertTrue(session.restore(search.copy(sources = setOf(url("remaining"), url("new"))), current))
        assertTrue(session.fromCache)
        assertEquals(current, session.preview?.singleOrNull()?.book)
        assertEquals(listOf("remaining"), session.preview?.singleOrNull()?.candidates?.map { it.source.name })
        assertTrue(session.restore(search.copy(sources = setOf(url("new"))), current))
        assertTrue(session.preview?.singleOrNull()?.candidates.orEmpty().isEmpty())
    }

    @Test fun candidateDirectoryIsOnlyResolvedOnFirstCacheAccess() = runTest {
        val folder = temp.newFolder()
        var lookups = 0
        val cache = SourceCandidateCache { lookups++; folder }
        assertEquals(0, lookups)
        assertNull(cache.read(book, false, emptyList()))
        cache.write(SourceChange(book, emptyList()), false)
        assertEquals(1, lookups)
    }

    @Test fun unavailableDirectoryIsACacheMissAndDoesNotBlockSourceChanges() = runTest {
        val disk = SourceCandidateCache { throw IllegalStateException("目录暂不可用") }
        assertNull(disk.read(book, false, emptyList()))
        disk.write(SourceChange(book, emptyList()), false)
        val session = kotlinx.coroutines.coroutineScope {
            val scan = SourceChangeSession(this, disk) { _, _, _, _, onSourceDone ->
                onSourceDone(url("active"), false)
                listOf(change("active"))
            }
            scan.open(request("active").copy(allSources = true), book, listOf(source("active")))
            scan
        }
        assertFalse(session.fromCache)
        assertEquals("active", session.preview?.singleOrNull()?.candidates?.singleOrNull()?.source?.name)
    }

    @Test fun openingWithDiskCacheRebindsSourcesWithoutDispatchingANewScan() = runTest {
        val folder = temp.newFolder()
        val search = request("disabled", "edited", "active").copy(allSources = true)
        val valid = candidate("active").let { row ->
            row.copy(book = row.book.copy(sourceId = row.source.url, url = "${row.source.url}/book", sourceVariables = mapOf("local" to "value")))
        }
        val stale = listOf("disabled", "edited").map { name -> candidate(name).let { it.copy(book = it.book.copy(sourceId = it.source.url)) } }
        SourceCandidateCache { folder }.write(SourceChange(book, stale + valid), checkAuthor = false)

        val session = SourceChangeSession(this, SourceCandidateCache { folder }) { _, _, _, _, _ ->
            error("Opening saved candidates must not scan sources again")
        }
        val sources = listOf(source("disabled").copy(enabled = false), source("edited").copy(rawJson = "{\"rule\":1}"), source("active").copy(name = "已改名"))
        session.open(search, book, sources)

        assertTrue(session.fromCache)
        val restored = checkNotNull(session.preview).single().candidates.single()
        assertEquals("已改名", restored.source.name)
        assertEquals(valid.book.url, restored.book.url)
        assertTrue(restored.book.sourceVariables.isEmpty())
        assertFalse(session.searching)
    }

    @Test fun corruptedDiskCacheFallsBackToFirstSearch() = runTest {
        val folder = temp.newFolder()
        val disk = SourceCandidateCache { folder }
        val search = request("active").copy(allSources = true)
        disk.write(SourceChange(book, emptyList()), checkAuthor = false)
        checkNotNull(folder.listFiles()).single().writeText("{truncated")
        var scans = 0
        val session = SourceChangeSession(this, disk) { _, _, _, _, onSourceDone ->
            scans++
            onSourceDone(url("active"), true)
            listOf(change(failures = 1))
        }

        session.open(search, book, listOf(source("active")))
        runCurrent()

        assertEquals(1, scans)
        assertFalse(session.fromCache)
    }

    @Test fun backgroundSearchSurvivesCloseAndOtherBookCannotReplaceIt() = runTest {
        val search = request("alternate").copy(allSources = true)
        val other = search.copy(ids = listOf("other"))
        val mayFinish = CompletableDeferred<Unit>()
        val session = SourceChangeSession(this) { _, _, _, _, onSourceDone ->
            mayFinish.await()
            onSourceDone(url("alternate"), false)
            listOf(change("alternate"))
        }
        try {
            session.start(search)
            runCurrent()
            assertTrue(session.continueInBackground(search))
            session.close(search)

            assertTrue(session.inBackground)
            assertTrue(session.searching)
            assertSame(search, session.request)
            assertFalse(session.restore(other))
            assertFalse(session.start(other))

            mayFinish.complete(Unit)
            runCurrent()
            assertFalse(session.searching)
            assertEquals(listOf(change("alternate")), session.preview)
            session.close(search)
            assertTrue(session.restore(search))
            assertTrue(session.fromCache)
        } finally {
            mayFinish.complete(Unit)
        }
    }

    @Test fun batchRetainsPerBookProgressTextAndFailureCounts() = runTest {
        val search = request("offline", single = false)
        val rows = listOf(change(failures = 1), change(failures = 1).copy(book = book.copy(id = "other")))
        val progressText = "2/2 · 第二本 · 书源 1/1"
        val mayFinish = CompletableDeferred<Unit>()
        val session = SourceChangeSession(this) { _, skip, progress, _, onSourceDone ->
            assertTrue(skip.isEmpty())
            repeat(rows.size) { onSourceDone(url("offline"), true) }
            progress(progressText)
            mayFinish.await()
            rows
        }

        session.start(search)
        runCurrent()
        assertEquals(progressText, session.status)
        assertEquals(0, session.failedSources)
        mayFinish.complete(Unit)
        runCurrent()

        assertNull(session.searchError)
        assertEquals(rows, session.preview)
    }
}
