package app.justread.data

import app.justread.domain.*
import app.justread.source.SearchHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SourceChangeTest {
    private fun source(name: String) = BookSource("https://$name.example", name, searchUrl = "/q", rawJson = "{}")
    private val from = source("one")
    private val old = Book("b", "《书 名》", "作者", sourceId = from.url, url = from.url + "/1", category = "古典",
        description = "原简介", coverUrl = from.url + "/cover", chapterIndex = 1, paragraphIndex = 1, characterOffset = 2,
        groupIds = listOf("g"), pinned = true, lastOpenedAt = 42,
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
        assertEquals(listOf("two", "three"), calls)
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
        var reportedBeforeNextSource = false
        planSourceChanges(listOf(old), listOf(two, three), ChangeSourceSettings(),
            search = { source, _ ->
                if (source == three) reportedBeforeNextSource = seen.any { it.isNotEmpty() }
                listOf(hit(source))
            },
            load = { source, _ -> candidate(source) },
            single = true,
            onPreview = { seen += it.candidates })
        assertTrue(reportedBeforeNextSource)
        assertEquals(listOf(two, three), seen.last().map { it.source })
    }

    @Test fun candidateChapterUsesTheCurrentChapterTitle() {
        val choice = matchEdition(old.copy(chapterIndex = 1), candidate(two, 6))
        assertEquals(2, choice.index)
        assertEquals("第10章 春日", candidate(two, 6).chapters[choice.index].title)
    }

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
        assertEquals(0, mapped.notes.first().paragraphIndex)
        assertEquals(note.sourceId, mapped.notes.first().sourceId)
        assertEquals(other, mapped.notes.last())
        val reset = file.rebindBook(old, to, 0, listOf("第一页"), 0 to 0, ChangeSourceSettings(
            migrateAuthor = false, migrateCover = false, migrateRemark = false, migrateCategory = false,
            migrateReadingProgress = false, deleteCachedChapters = true))
        assertEquals(to.author, reset.books.single().author)
        assertEquals(to.description, reset.books.single().description)
        assertEquals(0, reset.books.single().chapterIndex)
        assertFalse(reset.books.single().chapters.any { it.cached })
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
