package app.justread.ui.screens

import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.ui.estimatedReadingMinutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** 用本地日历边界验证页面看到的足迹、汇总与可删除的记录。 */
class ReadingHistoryTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 7)
    private val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
    private val entry = ActivityEntry("now", "a", "s", 0, "c", "open", start)

    @Test
    fun todayAndMonthIntersectBookAndEventFiltersAtLocalMidnight() {
        val first = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val next = today.withDayOfMonth(1).plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val note = Note("n", "a", 0, 0, "摘记", createdAt = start)
        val file = LibraryFile(
            activities = listOf(
                entry.copy(id = "previous", at = first - 1), entry.copy(id = "first", at = first),
                entry, entry.copy(id = "other", bookId = "b"), entry.copy(id = "ended", type = "finish"),
                entry.copy(id = "next", at = next), entry.copy(id = "tomorrow", at = start + 86_400_000L),
            ),
            notes = listOf(note, note.copy(id = "yesterday", createdAt = start - 1)),
        )
        val day = historyFor(file, "today", "open", "a", today, zone)
        assertEquals(listOf(entry), day.entries)
        assertEquals(1, day.noteCount)
        val month = historyFor(file, "month", "open", "a", today, zone)
        assertEquals(listOf("tomorrow", "now", "first"), month.entries.map { it.id })
        assertEquals(2, month.noteCount)
    }

    @Test
    fun profileUsesOnlyMeasuredTimeIncludingZeroAndKeepsTheLegacyFallback() {
        val legacy = listOf(
            entry.copy(id = "idle", at = start + 2_400_001L),
            entry.copy(id = "later", at = start + 600_000L), entry,
        )
        assertEquals(10L, estimatedReadingMinutes(legacy))
        val measured = entry.copy(id = "new", at = start + 3_000_000L, durationMillis = 0L)
        assertEquals(0L, estimatedReadingMinutes(legacy + measured))
        val mixed = legacy + measured.copy(durationMillis = 40_000L) +
            measured.copy(id = "switch", at = start + 3_060_000L, durationMillis = 30_000L)
        assertEquals(1L, estimatedReadingMinutes(mixed))
    }

    @Test
    fun profileAndHistoryUseTheLatestTwoHundredBeforeFiltering() {
        val oldest = entry.copy(type = "finish", durationMillis = 1_200_000L)
        val recent = List(200) { i -> entry.copy(id = "e$i", at = start + i + 1, durationMillis = 60_000L) }
        val file = LibraryFile(activities = listOf(oldest) + recent)
        assertEquals(200L, estimatedReadingMinutes(file.activities))
        assertEquals(recent.reversed(), historyFor(file, "all", "all", "", today, zone).entries)
        assertEquals(0, historyFor(file, "all", "finish", "", today, zone).entries.size)
    }

    @Test
    fun timelineAndChapterTotalsFollowLocalDaysAndStableBookSourceChapterIdentity() {
        val first = entry.copy(id = "yesterday", at = start - 1, durationMillis = 10_000L)
        val moved = entry.copy(id = "moved", chapterIndex = 7, at = start + 1, durationMillis = 20_000L)
        val file = LibraryFile(activities = listOf(
            entry, first, moved, entry.copy(id = "anotherBook", bookId = "b"),
            entry.copy(id = "anotherSource", sourceId = "t"), entry.copy(id = "anotherChapter", chapterId = "d"),
        ))
        val result = historyFor(file, "all", "all", "", today, zone)
        assertEquals(listOf(today, today.minusDays(1)), result.days.keys.toList())
        assertEquals(listOf(first), result.days.getValue(today.minusDays(1)))
        assertEquals(4, result.chapters.size)
        val chapter = result.chapters.first()
        assertEquals(moved, chapter.latest)
        assertEquals(3, chapter.count)
        assertEquals(30_000L, chapter.durationMillis)
        assertNull(result.chapters.last().durationMillis)
        val filtered = historyFor(file, "today", "all", "a", today, zone)
        assertEquals(3, filtered.chapters.size)
        assertEquals(20_000L, filtered.chapters.first().durationMillis)
    }

    @Test
    fun booksRankByMeasuredTimeThenVisitsWithoutEstimatingLegacyGaps() {
        val first = entry.copy(id = "first", durationMillis = 60_000L)
        val changed = entry.copy(id = "changed", sourceId = "t", at = start + 1, durationMillis = 20_000L)
        val longest = entry.copy(id = "longest", bookId = "b", durationMillis = 90_000L)
        val unmeasured = entry.copy(id = "old", bookId = "c", at = start + 600_000L)
        val file = LibraryFile(activities = listOf(
            first, longest, changed, unmeasured, unmeasured.copy(id = "older", at = start),
            entry.copy(id = "single", bookId = "d", durationMillis = 80_000L),
        ))
        val result = historyFor(file, "all", "all", "", today, zone)
        assertEquals(listOf("b", "a", "d", "c"), result.bookRanking.map { it.latest.bookId })
        assertEquals(changed, result.bookRanking[1].latest)
        assertEquals(2, result.bookRanking[1].chapterCount)
        assertNull(result.bookRanking.last().durationMillis)
        assertEquals(250_000L, result.durationMillis)
    }

    @Test
    fun aHistoryJumpRequiresTheSameBookAndEffectiveSourceEvenWhenTheIndexIsReused() {
        val chapter = ChapterMeta("c", "原章", sourceId = "t")
        val book = Book("a", "同名", "甲", sourceId = "s", chapters = listOf(ChapterMeta("new", "替换章"), chapter))
        val visit = entry.copy(sourceId = "t")
        assertEquals(1, book.historyChapterIndex(visit))
        assertNull(book.historyChapterIndex(entry))
        assertNull(book.historyChapterIndex(visit.copy(bookId = "b")))
        assertNull(book.historyChapterIndex(visit.copy(chapterId = "")))
        assertNull(book.historyChapterIndex(visit.copy(chapterId = "gone")))
        assertNull(book.copy(metadataOnly = true).historyChapterIndex(visit))
        assertNull(book.copy(chapters = listOf(chapter, chapter)).historyChapterIndex(visit))
        val local = book.copy(sourceId = null, chapters = listOf(chapter.copy(sourceId = null)))
        assertEquals(0, local.historyChapterIndex(entry.copy(sourceId = null)))
    }

    @Test
    fun clickRechecksTheLatestCatalogAndUsesProgressOnlyForTheCurrentChapter() {
        val chapter = ChapterMeta("c", "原章")
        val latest = Book(
            "a", "书名", "作者", sourceId = "s", chapters = listOf(ChapterMeta("new", "插入章"), chapter),
            chapterIndex = 1, paragraphIndex = 9, characterOffset = 3,
        )
        val file = LibraryFile(books = listOf(latest), activities = listOf(entry))
        val jumps = mutableListOf<Pair<Int, Int>>()
        val onOpen = { _: Book, index: Int, paragraph: Int -> jumps += index to paragraph }
        file.openHistoryEntry(entry, onOpen)
        file.copy(books = listOf(latest.copy(chapterIndex = 0))).openHistoryEntry(entry, onOpen)
        file.copy(books = listOf(latest.copy(sourceId = "other"))).openHistoryEntry(entry, onOpen)
        file.copy(books = emptyList()).openHistoryEntry(entry, onOpen)
        file.copy(activities = emptyList()).openHistoryEntry(entry, onOpen)
        assertEquals(listOf(1 to 9, 1 to 0), jumps)
    }

    @Test
    fun onlyAnUnfilteredLegacyOverviewCanEstimateGapsBetweenVisits() {
        val later = entry.copy(id = "later", bookId = "b", at = start + 600_000L)
        val file = LibraryFile(activities = listOf(entry, later, entry.copy(id = "last", at = start + 900_000L)))
        val all = historyFor(file, "all", "all", "", today, zone)
        assertEquals("旧版估算 15 分钟", all.durationLabel)
        assertEquals(listOf("a", "b"), all.bookRanking.map { it.latest.bookId })
        assertEquals("未计时", historyFor(file, "all", "all", "a", today, zone).durationLabel)
        val mixed = file.copy(activities = file.activities + entry.copy(id = "new", durationMillis = 1_000L))
        assertEquals("前台阅读 1 秒", historyFor(mixed, "all", "all", "", today, zone).durationLabel)
    }

    @Test
    fun oldFootprintsAndShortTimedVisitsHaveDifferentLabels() {
        assertEquals("未计时", historyDurationLabel(null))
        assertEquals("0 秒", historyDurationLabel(0))
        assertEquals("不足 1 秒", historyDurationLabel(550))
        assertEquals("42 秒", historyDurationLabel(42_500))
        assertEquals("2 分钟", historyDurationLabel(120_000))
        assertEquals("2 分 3 秒", historyDurationLabel(123_000))
        assertEquals("1 小时 5 分钟", historyDurationLabel(3_900_000))
    }

    @Test
    fun fallBackDayIncludesTheExtraHourAndStopsAtTheNextLocalMidnight() {
        val eastern = ZoneId.of("America/New_York")
        val fallBack = LocalDate.of(2026, 11, 1)
        val until = fallBack.plusDays(1).atStartOfDay(eastern).toInstant().toEpochMilli()
        val last = entry.copy(at = until - 1)
        val file = LibraryFile(activities = listOf(last, entry.copy(id = "next", at = until)))
        assertEquals(listOf(last), historyFor(file, "today", "all", "", fallBack, eastern).entries)
    }
}
