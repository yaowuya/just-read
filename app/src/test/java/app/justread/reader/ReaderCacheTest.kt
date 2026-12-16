package app.justread.reader

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.domain.ReaderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderCacheTest {
    private val remote = Book(
        "novel", "书", "作者", sourceId = "source", url = "book", chapterIndex = 1,
        chapters = List(12) { i -> ChapterMeta("c$i", "第$i 章", "url$i", cached = i < 2,
            vip = i == 2, paid = i == 3, volume = i == 4) },
    )

    @Test fun cacheFromReaderPositionSkipsRestrictedAndCountsPartialSuccessBeforeStop() = runTest {
        val visited = mutableListOf<Int>()
        val reports = mutableListOf<CacheProgress>()
        val file = LibraryFile(books = listOf(remote))
        assertEquals(listOf(10, 11), ChapterCache.choices(11))
        assertEquals(listOf(10, 20, 50, 70), ChapterCache.choices(70))
        ChapterCache.download(remote, 1, 10, { file }, { true }, { visited.size == 3 }, reports::add) { i ->
            visited += i
            if (i == 6) error("网络断开")
            true
        }
        assertEquals(listOf(5, 6, 7), visited)
        assertEquals(CacheProgress(total = 10, downloaded = 2, cached = 1, skipped = 3, failed = 1), reports.last())
        assertEquals(7, reports.last().completed)
    }

    @Test fun wifiPolicyAndSourceBindingAreRecheckedDuringTheBatch() = runTest {
        var file = LibraryFile(books = listOf(remote), settings = ReaderSettings(wifiOnlyDownloads = true))
        var wifi = true
        val failure = runCatching {
            ChapterCache.download(remote, 5, 3, { file }, { wifi }, { false }, {}) {
                wifi = false
                true
            }
        }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("Wi-Fi"))
        val stale = runCatching {
            ChapterCache.download(remote, 5, 3, { file }, { true }, { false }, {}) {
                file = file.copy(books = listOf(remote.copy(sourceId = "other")))
                true
            }
        }.exceptionOrNull()
        assertTrue(stale is IllegalStateException)
    }

    @Test fun aChapterOnlySourceChangeInvalidatesTheOldCacheDestination() {
        val rebound = remote.copy(chapters = remote.chapters.mapIndexed { index, chapter ->
            if (index == 5) chapter.copy(sourceId = "replacement") else chapter
        })
        assertTrue(!remote.sameChapter(rebound, 5))
        assertTrue(remote.sameChapter(rebound, 6))
    }

    @Test(expected = CancellationException::class)
    fun coroutineCancellationIsNotCountedAsAChapterFailure() = runTest {
        ChapterCache.download(remote, 5, 3, { LibraryFile(books = listOf(remote)) }, { true }, { false }, {}) {
            throw CancellationException()
        }
    }

    @Test fun cleanupProtectsCurrentSavedAnnotatedPurchasedLocalAndArchiveText() {
        val book = remote.copy(chapters = remote.chapters.map { it.copy(cached = true) })
        val file = LibraryFile(books = listOf(book), notes = listOf(Note("n", book.id, 6, 0, "摘录", createdAt = 0)))
        assertEquals(listOf(0, 7, 8, 9, 10, 11), ChapterCache.clearable(book, file, reading = 5))
        assertTrue(ChapterCache.clearable(book.copy(sourceId = null), file, 5).isEmpty())
        assertTrue(ChapterCache.clearable(book.copy(archiveKey = "archive"), file, 5).isEmpty())
        val alias = book.copy(chapters = book.chapters + book.chapters[5].copy(title = "章节别名"))
        assertEquals(listOf(0, 7, 8, 9, 10, 11), ChapterCache.clearable(alias, file, reading = 5))
        assertTrue(runCatching { ChapterCache.validateRemoval(book, file, 5, setOf(7, 8, 9, 10, 11, 0)) }.isFailure)
        assertTrue(runCatching { ChapterCache.validateRemoval(book, file, 5, setOf(0, 6)) }.isFailure)
        val renamed = book.copy(chapters = book.chapters.map { it.copy(url = "different") })
        assertTrue(runCatching { ChapterCache.validateRemoval(renamed, file, 5, setOf(0)) }.isFailure)
        ChapterCache.validateRemoval(book, file, 5, setOf(0, 11))
    }
}
