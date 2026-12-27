package app.justread.data

import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingFeaturesTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val book = Book("b", "书名", "作者", description = "原简介", chapters = listOf(ChapterMeta("c", "第一章", cached = true, paragraphCount = 1)))
    private val midnight = Instant.parse("2026-01-02T00:00:00Z").toEpochMilli()
    private val visit = ActivityEntry("visit", "b", null, 0, "c", "open", midnight - 10000, 0L)
    private val file = LibraryFile(books = listOf(book), activities = listOf(visit))

    @Test fun legacyVisitsRemainUnmeasuredAndControlsStayOff() {
        val old = json.decodeFromString<LibraryFile>("""{"activities":[{"id":"e","bookId":"b","chapterIndex":0,"chapterId":"c","type":"open","at":1}]}""")
        assertNull(old.activities.single().durationMillis)
        assertEquals(0, old.shelfColumns)
        assertEquals(false, old.settings.volumePageTurn || old.settings.verticalPageTurn || old.settings.keepScreenOn)
    }

    @Test fun clearingRemarkKeepsOriginalDescriptionAndProgress() {
        val text = "🌱".repeat(500)
        val changed = file.withBookRemark("b", "  $text ")
        assertEquals(text, changed.books.single().remark)
        assertEquals(file, changed.withBookRemark("b", "\n  "))
        assertThrows(IllegalArgumentException::class.java) { file.withBookRemark("b", text + "多") }
        assertThrows(IllegalArgumentException::class.java) { file.withBookRemark("b", "\u0000") }
        assertThrows(IllegalStateException::class.java) { file.withBookRemark("gone", "x") }
    }

    @Test fun returningToAnEarlierChapterIsANewVisitEvenWithinThirtySeconds() {
        val second = visit.copy(id = "second", chapterId = "other", at = visit.at + 1000)
        val back = visit.copy(id = "third", at = visit.at + 2000)
        assertNull(listOf(second, visit).lastConsecutiveVisit(back, ZoneOffset.UTC))
        assertEquals(visit, listOf(visit).lastConsecutiveVisit(back, ZoneOffset.UTC))
    }

    @Test fun rapidReopensOnlyReuseMeasuredVisitsToTheSameSourceAndLocalDay() {
        val next = visit.copy(id = "other", at = visit.at + 200)
        assertEquals(true, visit.canContinue(next, ZoneOffset.UTC))
        assertEquals(false, visit.canContinue(next.copy(sourceId = "different"), ZoneOffset.UTC))
        assertEquals(false, visit.canContinue(next.copy(at = midnight), ZoneOffset.UTC))
        assertEquals(false, visit.canContinue(next.copy(at = visit.at - 1), ZoneOffset.UTC))
        assertEquals(false, visit.copy(durationMillis = null).canContinue(next, ZoneOffset.UTC))
    }

    @Test fun onlyVisibleTimeIsCountedAcrossMidnightAndBackgroundGaps() {
        val crossed = file.withReadingTime(visit.id, midnight + 2_000, 6_000, ZoneOffset.UTC)
        assertEquals(listOf(2_000L, 4_000L), crossed.activities.map { it.durationMillis })
        val later = crossed.withReadingTime(visit.id, midnight + 62_000, 3_000, ZoneOffset.UTC)
        assertEquals(listOf(5_000L, 4_000L), later.activities.map { it.durationMillis })
        assertEquals(midnight, later.activities.first().at)
        assertSame(later, later.withReadingTime("deleted", midnight, 100, ZoneOffset.UTC))
        assertSame(later, later.withReadingTime(visit.id, midnight, -1, ZoneOffset.UTC))
    }

    @Test fun restoreKeepsTheLatestDurationOnlyForAnIdenticalVisit() {
        val newer = visit.copy(durationMillis = 30_000)
        val merged = mergeActivityTimes(file.activities, listOf(newer))
        assertEquals(listOf(newer), merged)
        assertEquals(merged, mergeActivityTimes(merged, listOf(newer)))
        assertEquals(merged, mergeActivityTimes(merged, listOf(newer.copy(bookId = "other", durationMillis = 50_000))))
    }

    @Test fun independentChapterSourceIsRestoredOnlyForUnambiguousLegacyRecords() {
        val local = book.copy(chapters = listOf(book.chapters.single().copy(sourceId = "sub")))
        val old = file.copy(books = listOf(local), activities = listOf(visit.copy(durationMillis = null)))
        val migrated = old.withLegacyActivitySources()
        assertEquals("sub", migrated.activities.single().sourceId)
        assertNull(old.copy(activities = listOf(visit)).withLegacyActivitySources().activities.single().sourceId)
        old.localBackup { _, _ -> listOf("正文") }.validate()
        migrated.copy(activities = listOf(visit.copy(sourceId = "sub"))).localBackup { _, _ -> listOf("正文") }.validate()
    }

    @Test fun midnightContinuationHasBoundedIdentityAndRetainsItsEvent() {
        val origin = visit.copy(id = "a".repeat(512), type = "switch")
        val crossed = file.copy(activities = listOf(origin)).withReadingTime(origin.id, midnight + 1000, 2000, ZoneOffset.UTC)
        assertEquals("switch", crossed.activities.first().type)
        assertEquals(origin.id, crossed.activities.first().continuedFrom)
        crossed.localBackup { _, _ -> listOf("正文") }.validate()
    }

    @Test fun localBackupKeepsRemarkAndTimeAndRejectsInvalidValues() {
        val payload = file.withBookRemark("b", "重读").localBackup { _, _ -> listOf("第一段") }
        payload.validate()
        val plain = BackupCodec.decode(BackupCodec.encode(payload, null), null)
        val encrypted = BackupCodec.decode(BackupCodec.encode(payload, "books".toCharArray()), "books".toCharArray())
        assertEquals(payload, plain)
        assertEquals(payload, encrypted)
        assertEquals("重读", payload.books.single().remark)
        assertEquals(0L, payload.activities.single().durationMillis)
        assertThrows(IllegalStateException::class.java) { payload.copy(books = listOf(book.copy(remark = "长".repeat(501)))).validate() }
        assertThrows(IllegalStateException::class.java) { payload.copy(activities = listOf(visit.copy(durationMillis = -1))).validate() }
    }

    @Test fun extendedIndexRetainsPrivateRemarkAndMeasuredTimeAcrossReopen() {
        val input = """{
            "books":[{"id":"b","title":"Book","author":"A","remark":"重读 🌱"}],
            "activities":[{"id":"e","bookId":"b","chapterIndex":0,"chapterId":"c","type":"open","at":1234,"durationMillis":42000}],
            "shelfColumns":4,
            "settings":{"volumePageTurn":true,"verticalPageTurn":true,"keepScreenOn":true,"reverseVolume":true}
        }"""
        val reopened = json.parseToJsonElement(json.encodeToString(json.decodeFromString<LibraryFile>(input)))
        assertEquals(json.parseToJsonElement(input), reopened)
    }
}
