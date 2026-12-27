package app.justread.data

import app.justread.domain.*
import app.justread.reader.Anchor
import app.justread.reader.ChapterOffsets
import app.justread.source.SearchHit
import app.justread.ui.shelfStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SourceChangeTest {
    private fun source(name: String) = BookSource("https://$name.example", name, searchUrl = "/q", rawJson = "{}")
    private val from = source("one")
    private val old = Book("b", "《书 名》", "作者", sourceId = from.url, url = from.url + "/1", category = "古典",
        description = "原简介", coverUrl = from.url + "/cover", chapterIndex = 1, paragraphIndex = 1, characterOffset = 2,
        groupIds = listOf("g"), pinned = true, lastOpenedAt = 42, remark = "留到冬天再读",
        chapters = listOf(ChapterMeta("aa", "序"), ChapterMeta("bb", "第十回 春天", cached = true)))
    private fun candidate(source: BookSource, size: Int = 3) = Book("candidate", "书名", "作者 著", sourceId = source.url,
        url = source.url + "/books/1", sourceLabel = source.name, description = "新简介", category = "小说",
        chapters = List(size) { ChapterMeta("dest-$it", if (it == 2) "第10章 春日" else "条目$it", source.url + "/$it") })
    private val two = source("two")
    private val three = source("three")
    private fun hit(source: BookSource) = SearchHit(source.url, source.name, "书名", "作者 著", source.url + "/books/1")

    @Test fun laterLongerSourceWinsAndLibraryNeverChangesDuringPreview() = runBlocking {
        val calls = mutableListOf<String>()
        val local = old.copy(id = "local", sourceId = null, url = null)
        val results = planSourceChanges(listOf(old, local), listOf(from, two, three, source("disabled").copy(enabled = false)),
            ChangeSourceSettings(checkAuthor = true), search = { source, _ -> calls += source.name; listOf(hit(source)) },
            load = { source, _ -> candidate(source, if (source == two) 3 else 6) })
        assertEquals(setOf("two", "three"), calls.toSet())
        assertEquals(three, results.first().candidates.single().source)
        assertEquals(ChangeStatus.Skipped, results.last().status)
        assertEquals(from.url, old.sourceId)
    }

    @Test fun failedAndMismatchedSourcesDoNotBlockLaterBooksAndCancellationPropagates() = runBlocking {
        val choices = planSourceChanges(listOf(old), listOf(two, three), ChangeSourceSettings(checkAuthor = true),
            search = { source, _ -> if (source == two) error("offline") else listOf(hit(source).copy(author = "其他人")) },
            load = { _, _ -> error("wrong author must not reach catalog") })
        assertEquals(ChangeStatus.Missing, choices.single().status)
        assertEquals(1, choices.single().failures)
        try {
            planSourceChanges(listOf(old), listOf(two), ChangeSourceSettings(), search = { _, _ -> throw CancellationException() },
                load = { _, _ -> error("unreachable") })
            fail("cancellation swallowed")
        } catch (_: CancellationException) { Unit }
    }

    @Test fun candidatesAreReportedBeforeRemainingSourcesFinish() = runBlocking {
        val seen = mutableListOf<List<Candidate>>()
        val previewed = CompletableDeferred<Unit>()
        val slowStarted = CompletableDeferred<Unit>()
        val releaseSlow = CompletableDeferred<Unit>()
        val job = launch {
            planSourceChanges(listOf(old), listOf(two, three), ChangeSourceSettings(),
                search = { source, _ ->
                    if (source == three) {
                        slowStarted.complete(Unit)
                        releaseSlow.await()
                    }
                    listOf(hit(source))
                },
                load = { source, _ -> candidate(source) },
                single = true,
                onPreview = { update ->
                    seen += update.candidates
                    if (update.candidates.isNotEmpty()) previewed.complete(Unit)
                })
        }
        withTimeout(5_000) { slowStarted.await() }
        withTimeout(5_000) { previewed.await() }
        assertTrue(seen.any { list -> list.any { it.source == two } })
        assertFalse(seen.last().any { it.source == three })
        releaseSlow.complete(Unit)
        job.join()
        assertEquals(listOf(two, three), seen.last().map { it.source })
    }

    @Test fun singleScanKeepsMetadataMatchesWithoutMeasuringText() = runBlocking {
        var measurements = 0
        val loaded = candidate(two, size = 0).copy(metadataOnly = true)
        val result = planSourceChanges(
            listOf(old), listOf(two), ChangeSourceSettings(),
            search = { source, _ -> listOf(hit(source)) },
            load = { _, _ -> loaded },
            single = true,
            measure = { _, _, _ -> measurements++; 123 },
        ).single()

        assertEquals(listOf(loaded), result.candidates.map { it.book })
        assertEquals(0, result.failures)
        assertEquals(0, measurements)
    }

    @Test fun batchScanDoesNotOfferMetadataMatchesForReplacement() = runBlocking {
        val result = planSourceChanges(
            listOf(old), listOf(two), ChangeSourceSettings(),
            search = { source, _ -> listOf(hit(source)) },
            load = { source, _ -> candidate(source).copy(metadataOnly = true) },
        ).single()

        assertTrue(result.candidates.isEmpty())
    }

    @Test fun sourceSearchesRunConcurrentlyInsteadOfBlockingOnOneSlowSite() = runBlocking {
        val started = Channel<String>(Channel.UNLIMITED)
        val gate = CompletableDeferred<Unit>()
        val job = launch {
            planSourceChanges(listOf(old), (1..4).map { source("s$it") }, ChangeSourceSettings(),
                search = { source, _ ->
                    started.send(source.name)
                    gate.await()
                    emptyList()
                },
                load = { _, _ -> error("no hit must not load") })
        }
        withTimeout(5_000) { started.receive() }
        withTimeout(5_000) { started.receive() }
        gate.complete(Unit)
        job.join()
    }

    @Test fun sourceSearchesAreBoundedByTheWorkerPool() = runBlocking {
        val started = Channel<String>(Channel.UNLIMITED)
        val gate = CompletableDeferred<Unit>()
        val active = AtomicInteger()
        val maxActive = AtomicInteger()
        val job = launch {
            planSourceChanges(listOf(old), (1..30).map { source("b$it") }, ChangeSourceSettings(),
                search = { source, _ ->
                    val now = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, now) }
                    started.send(source.name)
                    gate.await()
                    active.decrementAndGet()
                    emptyList()
                },
                load = { _, _ -> error("no hit must not load") })
        }
        repeat(24) { withTimeout(5_000) { started.receive() } }
        assertNull(withTimeoutOrNull(500) { started.receive() })
        assertEquals(24, maxActive.get())
        gate.complete(Unit)
        job.join()
        assertEquals(0, active.get())
    }

    @Test fun progressReportsCompletedSources() = runBlocking {
        val progress = mutableListOf<String>()
        planSourceChanges(listOf(old), listOf(two, three), ChangeSourceSettings(),
            search = { _, _ -> emptyList() }, load = { _, _ -> error("no hit must not load") },
            progress = { progress += it })
        assertEquals(2, progress.size)
        assertTrue(progress.last().endsWith("书源 2/2"))
    }

    @Test fun measureTimeoutKeepsTheMatchedCandidate() = runBlocking {
        val results = planSourceChanges(listOf(old), listOf(two), ChangeSourceSettings(sortByWordCount = true),
            search = { source, _ -> listOf(hit(source)) },
            load = { source, _ -> candidate(source) },
            single = true,
            measure = { _, _, _ -> withTimeout(1) { delay(20) }; 99 })
        val candidate = results.single().candidates.single()
        assertEquals(0, candidate.words)
        assertEquals(0, results.single().failures)
    }

    @Test fun sourceTimeLimitDoesNotDiscardAlreadyMatchedCatalog() = runTest {
        val result = planSourceChanges(listOf(old), listOf(two), ChangeSourceSettings(),
            search = { source, _ -> listOf(hit(source)) },
            load = { source, _ -> delay(28_000); candidate(source) },
            single = true,
            measure = { _, _, _ -> delay(3_000); 99 },
        ).single()
        assertEquals(0, result.failures)
        assertEquals(0, result.candidates.single().words)
    }

    @Test fun resettingReadingProgressMeasuresTheOpeningChapter() = runTest {
        val result = planSourceChanges(listOf(old), listOf(two), ChangeSourceSettings(migrateReadingProgress = false),
            search = { source, _ -> listOf(hit(source)) },
            load = { source, _ -> candidate(source) },
            single = true, resetPosition = true,
            measure = { _, _, index -> assertEquals(0, index); 99 },
        ).single().candidates.single()
        assertEquals(99, result.words)
        assertEquals(result.book.chapters.first().id, result.wordChapterId)
    }

    @Test fun candidateWordsAreMeasuredEvenWhenWordSortIsOff() = runBlocking {
        val calls = mutableListOf<String>()
        val results = planSourceChanges(listOf(old), listOf(two, three), ChangeSourceSettings(sortByWordCount = false),
            search = { source, _ -> listOf(hit(source)) },
            load = { source, _ -> candidate(source) },
            single = true,
            measure = { source, _, _ -> calls += source.name; if (source == two) 30 else 90 })
        assertEquals(setOf("two", "three"), calls.toSet())
        assertEquals(listOf(two, three), results.single().candidates.map { it.source })
        assertEquals(listOf(30, 90), results.single().candidates.map { it.words })
    }

    @Test fun resumedScanSkipsCompletedSourcesAndReportsEachCompletion() = runBlocking {
        val searched = mutableListOf<String>()
        val done = mutableListOf<String>()
        val progress = mutableListOf<String>()
        val results = planSourceChanges(listOf(old), listOf(two, three), ChangeSourceSettings(),
            search = { source, _ -> searched += source.name; emptyList() },
            load = { _, _ -> error("no hit") },
            progress = { progress += it },
            skip = setOf(two.url),
            onSourceDone = { url, _ -> done += url })
        assertEquals(setOf("three"), searched.toSet())
        assertEquals(listOf(three.url), done)
        assertTrue(progress.last().endsWith("书源 1/1"))
        assertEquals(ChangeStatus.Missing, results.single().status)
    }

    @Test fun resumedScanReportsFailedSourcesForFailureBase() = runBlocking {
        val done = mutableListOf<Pair<String, Boolean>>()
        val results = planSourceChanges(listOf(old), listOf(three), ChangeSourceSettings(),
            search = { _, _ -> error("offline") },
            load = { _, _ -> error("unreachable") },
            onSourceDone = { url, failed -> done += url to failed })
        assertEquals(listOf(three.url to true), done)
        assertEquals(1, results.single().failures)
    }

    @Test fun uncertainEditionRequiresExplicitConfirmation() = runBlocking {
        val current = old.copy(chapterIndex = 0, chapters = listOf(ChapterMeta("a", "序")))
        val other = candidate(two, 3).copy(title = "另一本书", author = "另一个人")
        var prompt: Triple<String, String, String>? = null
        val declined = chooseChapter(current, other) { currentLabel, targetLabel, source ->
            prompt = Triple(currentLabel, targetLabel, source)
            false
        }
        assertNull(declined)
        val recorded = checkNotNull(prompt)
        assertTrue(recorded.first.contains("第 1/1 章"))
        assertTrue(recorded.second.contains("第 1/3 章"))
        assertEquals(0, chooseChapter(current, other) { _, _, _ -> true })
    }

    @Test fun candidateChapterUsesTheCurrentChapterTitle() {
        val choice = matchEdition(old.copy(chapterIndex = 1), candidate(two, 6))
        assertEquals(2, choice.index)
        assertEquals("第10章 春日", candidate(two, 6).chapters[choice.index].title)
    }

    @Test fun switchingFromFinishedShortCatalogKeepsTheAnchorAndShowsUnreadChapters() {
        val current = old.copy(
            chapters = listOf(ChapterMeta("short-1", "第一章", from.url + "/1", cached = true)),
            chapterIndex = 0, paragraphIndex = 1, chapterFraction = 1f, finished = true,
        )
        val target = candidate(two).copy(author = current.author, chapters = listOf(
            ChapterMeta("long-1", "第一章", two.url + "/1"),
            ChapterMeta("long-2", "第二章", two.url + "/2"),
        ))
        val body = listOf("开头", "正文", "末句")
        val chapter = matchEdition(current, target).index
        val position = findPassage(body, "末句", current.paragraphIndex, current.characterOffset)
        val book = LibraryFile(books = listOf(current)).rebindBook(
            current, target, chapter, body, position, ChangeSourceSettings(),
        ).books.single()

        assertEquals("long-1", book.chapters[book.chapterIndex].id)
        assertEquals(2 to 2, book.paragraphIndex to book.characterOffset)
        assertEquals("已读 50.0%", shelfStatus(book))
        val readerPercent = ChapterOffsets(body).percent(
            book.chapterIndex, book.chapters.size, Anchor(book.paragraphIndex, book.characterOffset), book.finished,
        )
        assertEquals(50, readerPercent)
    }

    @Test fun switchingToAnEditionWithoutNewTextAfterTheOldEndingStaysFinished() {
        val current = completedCatalog(from, "序章", "第一章", "终章")
        val editions = listOf(
            remoteCatalog(two, "序章", "第一章", "终章"),
            remoteCatalog(two, "第一章", "终章"),
            remoteCatalog(two, "前言", "序章", "第一章", "终章"),
            remoteCatalog(two, "序章", "终章", "第一章"),
            remoteCatalog(two, "前言", "序章", "终章", "第一章"),
        )
        for (edition in editions) {
            val saved = current.switchTo(edition)
            assertEquals("终章", saved.chapters[saved.chapterIndex].title)
            assertEquals(edition.chapters.map { it.title }.joinToString(), "已读完", shelfStatus(saved))
        }
    }

    @Test fun nonReadableTrailingEntriesDoNotReopenCompletedReading() {
        val current = completedCatalog(from, "终章")
        val target = remoteCatalog(two, "终章", "第二卷", "付费章", "缺少正文地址")
        val entries = target.chapters
        val saved = current.switchTo(target.copy(chapters = listOf(
            entries[0], entries[1].copy(volume = true), entries[2].copy(vip = true), entries[3].copy(url = null),
        )))
        assertEquals("已读完", shelfStatus(saved))
    }

    @Test fun replacingOmittedEarlierEntriesWithNewReadableTailStillReopensCompletedReading() {
        val current = completedCatalog(from, "序章", "第一章", "终章")
        val target = remoteCatalog(two, "终章", "番外")
        val saved = current.switchTo(target)
        assertEquals("终章", saved.chapters[saved.chapterIndex].title)
        assertEquals("已读 50.0%", shelfStatus(saved))
    }

    @Test fun oldTrailingVolumeDoesNotHideNewReadableTextAtTheMappedAnchor() {
        val current = completedCatalog(from, "终章", "番外卷").let { book ->
            book.copy(chapters = listOf(book.chapters[0], book.chapters[1].copy(volume = true, url = null)))
        }
        val target = remoteCatalog(two, "终章", "番外卷", "番外").let { book ->
            book.copy(chapters = listOf(book.chapters[0], book.chapters[1].copy(volume = true, url = null), book.chapters[2]))
        }
        val saved = current.switchTo(target, 0 to 0)
        assertEquals("番外", saved.chapters[saved.chapterIndex].title)
        assertEquals(0f, saved.chapterFraction ?: -1f, 0f)
        assertFalse(saved.finished)
    }

    @Test fun finishedBookNotAtOldEndStillReopensWhenNewSourceAddsReadableChapters() {
        val current = completedCatalog(from, "第一章", "第二章").copy(chapterIndex = 0)
        val target = remoteCatalog(two, "第一章", "第二章", "第三章")
        val saved = current.switchTo(target)
        assertFalse(saved.finished)
        assertEquals("已读 33.3%", shelfStatus(saved))
    }

    @Test fun nonConfidentMatchWithTrailingVolumeStillReopensWhenNewChaptersFollow() {
        val current = completedCatalog(from, "第五百章 决战", "第二卷").let { book ->
            book.copy(chapters = listOf(book.chapters[0], book.chapters[1].copy(volume = true, url = null)))
        }
        val target = remoteCatalog(two, "第500章 决战", "第二卷", "第501章 新篇").let { book ->
            book.copy(
                author = "作者：${current.author}",
                chapters = listOf(book.chapters[0], book.chapters[1].copy(volume = true, url = null), book.chapters[2]),
            )
        }
        assertFalse(matchEdition(current, target).confident)
        val saved = current.switchTo(target, 0 to 0)
        assertFalse(saved.finished)
        assertNotEquals("已读完", shelfStatus(saved))
    }

    @Test fun nonConfidentMatchWithOmittedEarlierChaptersStillReopensOnNewTail() {
        val current = completedCatalog(from, "序章", "第一章", "第五百章 决战")
        val target = remoteCatalog(two, "第500章 决战", "第501章 新篇").copy(author = "作者：${current.author}")
        assertFalse(matchEdition(current, target).confident)
        val saved = current.switchTo(target)
        assertFalse(saved.finished)
        assertEquals("已读 50.0%", shelfStatus(saved))
    }

    @Test fun finishedBookWithLargerTocCountStillReopensWhenNewSourceAddsChapters() {
        val current = completedCatalog(from, "第一章").copy(tocCount = 10)
        val target = remoteCatalog(two, "第一章", "第二章")
        val saved = current.switchTo(target)
        assertFalse(saved.finished)
        assertEquals("已读 50.0%", shelfStatus(saved))
    }

    @Test fun archivePredicateDetectsNewReadableTailWithoutRemoteUrl() {
        val archiveChapters = listOf(
            ChapterMeta("a-1", "第一章", url = null),
            ChapterMeta("a-2", "第二章", url = null),
        )
        val current = Book(
            id = "archive", title = old.title, author = old.author,
            chapters = archiveChapters.take(1), chapterIndex = 0, finished = true,
        )
        val localReadable: (ChapterMeta) -> Boolean = { !it.volume && !it.locked }
        val extended = current.copy(chapters = archiveChapters)
        assertTrue(hasNewReadableTail(current, extended, target = 0, readable = localReadable))

        val lockedTail = current.copy(chapters = listOf(archiveChapters[0], archiveChapters[1].copy(vip = true)))
        assertFalse(hasNewReadableTail(current, lockedTail, target = 0, readable = localReadable))

        val same = current.copy(chapters = archiveChapters.take(1))
        assertFalse(hasNewReadableTail(current, same, target = 0, readable = localReadable))
    }

    @Test fun switchingWithoutLocalCoverAdoptsCandidateCoverForBackgroundRefresh() {
        val targetCover = "${two.url}/cover.jpg"
        val target = candidate(two).copy(coverUrl = targetCover, coverRevision = 0L)
        val noLocalCover = old.copy(coverUrl = "${from.url}/broken.jpg", coverRevision = 0L)

        val saved = LibraryFile(books = listOf(noLocalCover)).rebindBook(
            noLocalCover, target, 2, listOf("正文"), 0 to 0, ChangeSourceSettings(migrateCover = true),
        ).books.single()

        assertEquals(targetCover, saved.coverUrl)
        assertEquals(0L, saved.coverRevision)
        assertEquals(targetCover, saved.pendingShelfCoverUrl())
    }

    @Test fun switchingWhenLocalCoverFileIsMissingResetsRevisionAndAdoptsCandidateCover() {
        val targetCover = "${two.url}/cover.jpg"
        val target = candidate(two).copy(coverUrl = targetCover, coverRevision = 0L)
        val missingFile = old.copy(coverUrl = "${from.url}/gone.jpg", coverRevision = 99L)

        val saved = LibraryFile(books = listOf(missingFile)).rebindBook(
            missingFile, target, 2, listOf("正文"), 0 to 0, ChangeSourceSettings(migrateCover = true),
            hasLocalCover = false,
        ).books.single()

        assertEquals(targetCover, saved.coverUrl)
        assertEquals(0L, saved.coverRevision)
        assertEquals(targetCover, saved.pendingShelfCoverUrl())
    }

    @Test fun switchingWithLocalCoverRespectsMigrateCoverSetting() {
        val targetCover = "${two.url}/new-cover.jpg"
        val target = candidate(two).copy(coverUrl = targetCover, coverRevision = 0L)
        val withLocalCover = old.copy(coverUrl = "${from.url}/saved.jpg", coverRevision = 99L)

        val kept = LibraryFile(books = listOf(withLocalCover)).rebindBook(
            withLocalCover, target, 2, listOf("正文"), 0 to 0, ChangeSourceSettings(migrateCover = true),
        ).books.single()
        assertEquals(withLocalCover.coverUrl, kept.coverUrl)
        assertEquals(99L, kept.coverRevision)
        assertNull(kept.pendingShelfCoverUrl())

        val replaced = LibraryFile(books = listOf(withLocalCover)).rebindBook(
            withLocalCover, target, 2, listOf("正文"), 0 to 0, ChangeSourceSettings(migrateCover = false),
        ).books.single()
        assertEquals(targetCover, replaced.coverUrl)
        assertEquals(0L, replaced.coverRevision)
        assertEquals(targetCover, replaced.pendingShelfCoverUrl())
    }

    private fun remoteCatalog(source: BookSource, vararg titles: String) = Book(
        id = source.name, title = old.title, author = old.author, sourceId = source.url, url = source.url + "/book",
        chapters = titles.mapIndexed { i, title -> ChapterMeta("${source.name}-$i", title, "${source.url}/c/$i") },
        tocCount = titles.size,
    )

    private fun completedCatalog(source: BookSource, vararg titles: String) =
        remoteCatalog(source, *titles).copy(chapterIndex = titles.lastIndex, chapterFraction = 1f, lastOpenedAt = 42, finished = true)

    private fun Book.switchTo(candidate: Book, position: Pair<Int, Int> = 0 to 4): Book =
        LibraryFile(books = listOf(this)).rebindBook(
            this, candidate, matchEdition(this, candidate).index, listOf("已读末句"), position, ChangeSourceSettings(),
        ).books.single()

    @Test fun migrationPreservesUserFieldsAndRemapsOnlyMatchingBookmarks() {
        val to = candidate(two)
        val note = Note("n", old.id, 1, 1, "春天", createdAt = 9, chapterId = "bb", sourceId = old.sourceId,
            paragraphFingerprint = ReaderMark.fingerprint("春天来了"))
        val other = note.copy(id = "other", bookId = "other")
        val file = LibraryFile(books = listOf(old), notes = listOf(note, other))
        val mapped = file.rebindBook(old, to, 2, listOf("春天来了", "后记"), 0 to 2, ChangeSourceSettings())
        val saved = mapped.books.single()
        assertEquals(old.id, saved.id)
        assertEquals(2, saved.chapterIndex)
        assertEquals(2, saved.characterOffset)
        assertEquals(old.groupIds, saved.groupIds)
        assertEquals(old.coverUrl, saved.coverUrl)
        assertEquals(old.author, saved.author)
        assertEquals(old.description, saved.description)
        assertTrue(saved.pinned)
        assertEquals(2, mapped.notes.first().chapterIndex)
        assertEquals("dest-2", mapped.notes.first().chapterId)
        assertEquals(0, mapped.notes.first().paragraphIndex)
        assertEquals(two.url, mapped.notes.first().sourceId)
        assertEquals(ReaderMark.fingerprint("春天来了"), mapped.notes.first().paragraphFingerprint)
        assertEquals(other, mapped.notes.last())
        val reset = file.rebindBook(old, to, 0, listOf("第一页"), 0 to 0, ChangeSourceSettings(
            migrateAuthor = false, migrateCover = false, migrateRemark = false, migrateCategory = false,
            migrateReadingProgress = false, deleteCachedChapters = true))
        assertEquals(to.author, reset.books.single().author)
        assertEquals(to.description, reset.books.single().description)
        assertEquals(old.remark, reset.books.single().remark)
        assertEquals(0, reset.books.single().chapterIndex)
        assertFalse(reset.books.single().chapters.any { it.cached })
    }

    @Test fun sourceChangeRebindsCurrentChapterMarksAndKeepsUnmatchedOnes() {
        val to = candidate(two)
        val matched = ReaderMark(
            "m1", old.id, old.sourceId, "bb", 0, ReaderMark.fingerprint("春天来了"), "amber",
            createdAt = 1, selectedText = "春天",
        )
        val unmatched = ReaderMark(
            "m2", old.id, old.sourceId, "bb", 0, ReaderMark.fingerprint("旧文"), "mint",
            createdAt = 2, selectedText = "不存在",
        )
        val file = LibraryFile(books = listOf(old), marks = listOf(matched, unmatched))
        var unmigrated = 0
        val mapped = file.rebindBook(
            old, to, 2, listOf("春天来了", "后记"), 0 to 0, ChangeSourceSettings(),
            onUnmigrated = { unmigrated = it },
        )
        val rebound = mapped.marks.first { it.id == "m1" }
        assertEquals("dest-2", rebound.chapterId)
        assertEquals(two.url, rebound.sourceId)
        assertEquals(0, rebound.paragraphIndex)
        assertEquals(ReaderMark.fingerprint("春天来了"), rebound.fingerprint)
        assertEquals(unmatched, mapped.marks.first { it.id == "m2" })
        assertEquals(1, unmigrated)
    }

    @Test fun chapterRebindMovesNotesAndMarksToTheNewChapter() {
        val oldChapter = ChapterMeta("old", "第一章", "/c/1", cached = true)
        val newChapter = ChapterMeta("new", "第一章", "/c/9", cached = true, sourceId = two.url)
        val book = old.copy(chapters = listOf(oldChapter), chapterIndex = 0, paragraphIndex = 0)
        val note = Note(
            "n", book.id, 0, 0, "春天", createdAt = 1, chapterId = "old", sourceId = from.url,
            paragraphFingerprint = ReaderMark.fingerprint("春天来了"),
        )
        val mark = ReaderMark(
            "m", book.id, from.url, "old", 0, ReaderMark.fingerprint("春天来了"), "amber",
            createdAt = 2, selectedText = "春天",
        )
        val file = LibraryFile(books = listOf(book), notes = listOf(note), marks = listOf(mark))
        val rebound = file.rebindChapterAnnotations(
            book.id, oldChapter, 0, newChapter, 0, two.url, listOf("春天来了", "后记"),
        )
        assertEquals(0, rebound.unmigratedMarks)
        assertEquals(0, rebound.unmigratedNotes)
        assertEquals("new", rebound.file.notes.single().chapterId)
        assertEquals(two.url, rebound.file.notes.single().sourceId)
        assertEquals(0, rebound.file.notes.single().paragraphIndex)
        assertEquals("new", rebound.file.marks.single().chapterId)
        assertEquals(two.url, rebound.file.marks.single().sourceId)
        assertEquals(ReaderMark.fingerprint("春天来了"), rebound.file.marks.single().fingerprint)
    }

    @Test fun chapterRebindKeepsUnverifiedNotesAndClampsVerifiedOffsets() {
        val oldChapter = ChapterMeta("old", "第一章", "/c/1", cached = true)
        val newChapter = ChapterMeta("new", "第一章", "/c/9", cached = true, sourceId = two.url)
        val book = old.copy(chapters = listOf(oldChapter), chapterIndex = 0, paragraphIndex = 0)
        val verified = Note(
            "n1", book.id, 0, 0, "春天", createdAt = 1, chapterId = "old", sourceId = from.url,
            paragraphFingerprint = ReaderMark.fingerprint("春天来了"), characterOffset = 180,
        )
        val ambiguous = Note(
            "n2", book.id, 0, 0, "消失了", createdAt = 2, chapterId = "old", sourceId = from.url,
            characterOffset = 180,
        )
        val file = LibraryFile(books = listOf(book), notes = listOf(verified, ambiguous))
        val rebound = file.rebindChapterAnnotations(
            book.id, oldChapter, 0, newChapter, 0, two.url, listOf("春天来了", "后记"),
        )
        assertEquals(1, rebound.unmigratedNotes)
        val migrated = rebound.file.notes.first { it.id == "n1" }
        assertEquals("new", migrated.chapterId)
        assertEquals(4, migrated.characterOffset)
        assertEquals(ambiguous, rebound.file.notes.first { it.id == "n2" })
    }

    @Test fun resettingProgressDoesNotRebindReadingChapterMarksIntoFirstChapter() {
        val to = candidate(two)
        val reading = ChapterMeta("bb", "第十回 春天", cached = true)
        val book = old.copy(chapterIndex = 1, chapters = listOf(ChapterMeta("aa", "序"), reading))
        val mark = ReaderMark(
            "m", book.id, from.url, "bb", 0, ReaderMark.fingerprint("春天来了"), "amber",
            createdAt = 1, selectedText = "春天",
        )
        val file = LibraryFile(books = listOf(book), marks = listOf(mark))
        var unmigrated = 0
        val mapped = file.rebindBook(
            book, to, 0, listOf("春天来了", "后记"), 0 to 0,
            ChangeSourceSettings(migrateReadingProgress = false),
            onUnmigrated = { unmigrated = it },
        )
        assertEquals(mark, mapped.marks.single())
        assertEquals(1, unmigrated)
    }

    @Test fun reportingSummaryCarriesUnmigratedMarks() = runBlocking {
        val previews = planSourceChanges(
            listOf(old), listOf(two), ChangeSourceSettings(),
            search = { s, _ -> listOf(hit(s)) }, load = { s, _ -> candidate(s) },
        )
        val summary = applySourceChangesReporting(previews) { _, _ ->
            ChangeResult(old, unmigratedMarks = 2, unmigratedNotes = 1)
        }
        assertEquals(1, summary.changed)
        assertEquals(2, summary.unmigratedMarks)
        assertEquals(1, summary.unmigratedNotes)
    }

    @Test fun applyCountsRejectionsAndFailuresSeparatelyAndKeepsCompletedBooks() = runBlocking {
        val rows = listOf(old, old.copy(id = "x"), old.copy(id = "z"), old.copy(id = "a", sourceId = null, url = null))
        val previews = planSourceChanges(rows, listOf(two), ChangeSourceSettings(), search = { s, _ -> listOf(hit(s)) },
            load = { s, _ -> candidate(s) })
        val summary = applySourceChanges(previews) { item, _ ->
            when (item.book.id) { "x" -> error("read failed"); "z" -> null; else -> item.book }
        }
        assertEquals(1, summary.changed)
        assertEquals(1, summary.failed)
        assertEquals(2, summary.skipped)
    }
}
