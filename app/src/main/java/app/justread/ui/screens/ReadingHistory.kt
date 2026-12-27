package app.justread.ui.screens

import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.ui.estimatedReadingMinutes
import app.justread.ui.measuredReadingMillis
import app.justread.ui.recentReadingEntries
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// 目录可重排，同一序号或同名章节不能互认。缺少稳定 ID 的旧足迹保持独立。
private data class HistoryChapterKey(
    val bookId: String,
    val sourceId: String?,
    val chapterId: String,
    val unboundId: String?,
)

private fun ActivityEntry.chapterKey() = HistoryChapterKey(bookId, sourceId, chapterId, id.takeIf { chapterId.isBlank() })

/** 足迹没有原文可供二次核对，单章换源后不能用整书来源或旧序号兜底。 */
internal fun Book.historyChapterIndex(entry: ActivityEntry): Int? {
    if (metadataOnly || id != entry.bookId || entry.chapterId.isBlank()) return null
    return chapters.indices.singleOrNull { index ->
        val chapter = chapters[index]
        chapter.id == entry.chapterId && chapter.sourceOf(this) == entry.sourceId
    }
}

/** 点击时再读一次书库，防止列表显示后目录重排、换源或足迹被删。只有当前章节沿用书中进度。 */
internal fun LibraryFile.openHistoryEntry(entry: ActivityEntry, onOpen: (Book, Int, Int) -> Unit) {
    val current = activities.firstOrNull { it.id == entry.id } ?: return
    if (current.chapterKey() != entry.chapterKey()) return
    val book = books.firstOrNull { it.id == current.bookId } ?: return
    val index = book.historyChapterIndex(current) ?: return
    onOpen(book, index, if (index == book.chapterIndex) book.paragraphIndex else 0)
}

/** 按新到旧的同组足迹汇总，保留最近一条用来校验回跳位置。 */
internal class HistorySummary(entries: List<ActivityEntry>) {
    val latest = entries.first()
    val count = entries.size
    val chapterCount = entries.distinctBy { it.chapterKey() }.size
    val durationMillis = measuredReadingMillis(entries)
}

/** 各视图共享同一组倒序足迹，清空筛选结果时只提交这些记录的 ID。 */
internal class HistorySelection(
    val entries: List<ActivityEntry>,
    val noteCount: Int,
    val filtered: Boolean,
    zone: ZoneId,
) {
    val durationMillis = measuredReadingMillis(entries)
    // 筛选可能移除中间的足迹，不能把筛选后相邻的时间差算到选中的书或章节上。
    val durationLabel = when {
        durationMillis != null -> "前台阅读 ${historyDurationLabel(durationMillis)}"
        filtered || entries.isEmpty() -> "未计时"
        else -> "旧版估算 ${estimatedReadingMinutes(entries)} 分钟"
    }
    val days = entries.groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }
    val chapters = entries.groupBy { it.chapterKey() }.values.map(::HistorySummary)
    // 同一本书换源后仍在同一行。未计时的书列在实测记录之后，同分按足迹数、最近阅读时间排。
    val bookRanking = entries.groupBy { it.bookId }.values.map(::HistorySummary).sortedWith(
        compareByDescending<HistorySummary> { it.durationMillis }.thenByDescending { it.count }
            .thenByDescending { it.latest.at },
    )
    val readingDays = days.size
    val bookCount = bookRanking.size
}

/** 先按当地日历、书籍和事件筛选。笔记和书签不属于某次打开或切章，沿用日期与书籍条件。 */
internal fun historyFor(
    file: LibraryFile, period: String, type: String, bookId: String,
    today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault(),
): HistorySelection {
    val range = historyRange(period, today, zone)
    fun matches(id: String, at: Long) = (bookId.isEmpty() || bookId == id) && at in range
    val entries = recentReadingEntries(file.activities).filter {
        matches(it.bookId, it.at) && (type == "all" || it.type == type)
    }
    val bookIds = file.books.mapTo(mutableSetOf()) { it.id }
    return HistorySelection(
        entries = entries,
        filtered = period != "all" || type != "all" || bookId.isNotEmpty(),
        zone = zone,
        noteCount = file.notes.count { matches(it.bookId, it.createdAt) } +
            file.marks.count { it.bookId in bookIds && matches(it.bookId, it.createdAt) },
    )
}

/** 时长先合计再显示。旧版足迹与刚开始计时的记录要可区分。 */
internal fun historyDurationLabel(millis: Long?): String {
    if (millis == null) return "未计时"
    if (millis in 1L..999L) return "不足 1 秒"
    val seconds = millis / 1_000L
    val minutes = seconds / 60
    return when {
        minutes >= 60 -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
        minutes == 0L -> "$seconds 秒"
        seconds % 60 == 0L -> "$minutes 分钟"
        else -> "$minutes 分 ${seconds % 60} 秒"
    }
}

private fun historyRange(period: String, today: LocalDate, zone: ZoneId): LongRange {
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    val (first, afterLast) = when (period) {
        "today" -> today to today.plusDays(1)
        "month" -> today.withDayOfMonth(1).let { it to it.plusMonths(1) }
        "week" -> monday to monday.plusWeeks(1)
        "last" -> monday.minusWeeks(1) to monday
        else -> return Long.MIN_VALUE..Long.MAX_VALUE
    }
    // 夏令时切换日可能只有 23 小时，也可能有 25 小时，两个边界需分别转为当地零点。
    fun startOfDay(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()
    return startOfDay(first) until startOfDay(afterLast)
}
