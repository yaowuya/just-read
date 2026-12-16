package app.justread.ui.screens

import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.domain.ReaderMark
import app.justread.domain.RssSource
import app.justread.rss.RssFeedParser
import app.justread.rss.RssItem
import app.justread.rss.RssPage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TaskHistoryTest {
    private val book = Book("a", "同名", "甲", sourceId = "s", chapters = listOf(
        ChapterMeta("new", "序"), ChapterMeta("old", "原章"),
    ))
    private val raw = "回到这一段"
    private val note = Note("n", book.id, 0, 0, "这一段", "想法", 10L, characterOffset = 2,
        chapterId = "old", sourceId = "s", paragraphFingerprint = ReaderMark.fingerprint(raw))
    private val mark = ReaderMark("m", book.id, "s", "old", 0, ReaderMark.fingerprint(raw), "mint", createdAt = 11L)

    @Test
    fun reorderedChaptersKeepTheAnchorAndTheOriginalForUndo() = runTest {
        val file = LibraryFile(books = listOf(book), notes = listOf(note), marks = listOf(mark))
        var reads = 0
        val rows = resolveNoteRecords(file, null) { bookId, chapterId ->
            assertEquals("a", bookId)
            assertEquals("old", chapterId)
            reads++
            listOf(raw)
        }
        assertEquals(1, reads)
        assertEquals(listOf(1, 1), rows.map { it.chapterIndex })
        assertEquals(mark, rows.first().mark)
        assertEquals(raw, rows.first().quote)
        assertEquals(note, rows.last().note)
        assertEquals(2, rows.last().note.characterOffset)
        assertEquals(1, rows.last().forExport().chapterIndex)
    }

    @Test
    fun staleAndPartialBindingsCannotJumpOrBorrowAnotherParagraph() = runTest {
        val file = LibraryFile(books = listOf(book), notes = listOf(
            note.copy(id = "source", sourceId = "other"),
            note.copy(id = "unknown", chapterId = "gone"),
            note.copy(id = "partial", paragraphFingerprint = null),
            note.copy(id = "changed", paragraphFingerprint = "stale"),
            note.copy(id = "offset", characterOffset = 200),
            note.copy(id = "orphan", bookId = "gone"),
        ), marks = listOf(mark.copy(fingerprint = "stale")))
        val records = resolveNoteRecords(file, null) { _, _ -> listOf(raw) }
        assertEquals(7, records.size)
        records.forEach {
            assertNull(it.chapterIndex)
            assertEquals(-1, it.forExport().chapterIndex)
        }
        assertEquals(false, records.first().quote.contains(raw))
    }

    @Test
    fun legacyNotesRequireTheQuoteAtTheSavedParagraph() = runTest {
        val legacy = note.copy(chapterId = null, sourceId = null, paragraphFingerprint = null)
        val file = LibraryFile(books = listOf(book), notes = listOf(legacy, legacy.copy(id = "wrong", quote = "别的段落")))
        val records = resolveNoteRecords(file, book.id) { _, _ -> listOf(raw) }
        assertEquals(listOf(0, null), records.map { it.chapterIndex })
    }

    @Test
    fun historyUsesLocalMondaysAndBookIdsAndIncludesHighlights() {
        val zone = ZoneId.of("Asia/Shanghai")
        val monday = LocalDate.of(2026, 12, 7)
        val start = monday.atStartOfDay(zone).toInstant().toEpochMilli()
        val entry = ActivityEntry("current", book.id, "s", 0, "old", "open", start)
        val file = LibraryFile(books = listOf(book, book.copy(id = "b", author = "乙")),
            activities = listOf(entry, entry.copy(id = "other", bookId = "b"), entry.copy(id = "last", at = start - 1)),
            notes = listOf(note.copy(createdAt = start), note.copy(id = "last", createdAt = start - 1)),
            marks = listOf(mark.copy(createdAt = start), mark.copy(id = "gone", bookId = "gone", createdAt = start)))
        val current = historyFor(file, "week", "all", "a", monday.plusDays(6), zone)
        assertEquals(listOf(entry), current.entries)
        assertEquals(2, current.noteCount)
        assertEquals(1, current.readingDays)
        assertEquals(2, historyFor(file, "week", "open", "", monday, zone).bookCount)
        assertEquals("last", historyFor(file, "last", "open", "", monday, zone).entries.single().id)
        assertEquals(1, book.boundChapterIndex("s", "old"))
        assertNull(book.boundChapterIndex("different", "old"))
        assertNull(book.boundChapterIndex("s", "missing"))
    }

    @Test
    fun feedFollowsNextLinksWithoutRepeatingPagesOrArticles() {
        val source = RssSource("https://example.org/first", "例")
        val item = RssItem("条目", "https://example.org/item", "摘要")
        val first = FeedSession.start(source, source.url)
        val second = first.append(RssPage("例", listOf(item), "https://example.org/second"))
        assertEquals("https://example.org/second", second.nextUrl)
        val last = second.append(RssPage("例", listOf(item, item.copy(link = "https://example.org/other")), source.url + "#loop"))
        assertNull(last.nextUrl)
        assertEquals(2, last.items.size)
        assertNull(first.append(RssPage("例", listOf(item), "https://elsewhere.org/feed")).nextUrl)
    }

    @Test
    fun declarativeNextLinkWinsOverPageNumberAndStopsWhenAbsent() {
        val source = RssSource("https://example.org/feed", "例", ruleArticles = "@CSS:article",
            ruleTitle = "@CSS:a@text", ruleLink = "@CSS:a@href", ruleNextPage = "@CSS:a.next@href")
        val first = FeedSession.start(source, "https://example.org/feed/{{page}}")
        val article = """<article><a href="/one">条目</a></article>"""
        val html = article + """<a class="next" href="/continue?cursor=73">更多</a>"""
        val next = first.append(RssFeedParser.parse(html, source, requireNotNull(first.nextUrl)))
        assertEquals("https://example.org/continue?cursor=73", next.nextUrl)
        assertEquals("https://example.org/feed/1", first.nextUrl)
        val last = next.append(RssFeedParser.parse(article, source, requireNotNull(next.nextUrl)))
        assertNull(last.nextUrl)
        assertEquals(1, last.items.size)
    }

    @Test
    fun feedTemplateIsBoundToTheSelectedCategoryAndPageLimit() {
        val source = RssSource("https://example.org/feed", "例", sortUrl = "甲::/a&&乙::/b/{{page}}", ruleNextPage = "PAGE")
        val category = RssFeedParser.categories(source).last()
        var state = FeedSession.start(source, category.second)
        repeat(RssFeedParser.MAX_PAGES) { i ->
            assertEquals("https://example.org/b/${i + 1}", state.nextUrl)
            state = state.append(RssPage("例", listOf(RssItem("$i", "https://example.org/$i", ""))))
        }
        assertNull(state.nextUrl)
    }
}
