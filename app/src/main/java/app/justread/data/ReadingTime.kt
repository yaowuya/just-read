package app.justread.data

import app.justread.domain.ActivityEntry
import app.justread.domain.LibraryFile
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// 夏令时结束的当地自然日可能是 25 小时。每次结算仅针对一个短前台时段。
internal const val MAX_READING_DAY_MS = 25 * 60 * 60 * 1000L

private fun Long.readingDay(zone: ZoneId): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

/** 仅合并紧邻的重复打开，A → B → A 必须产生最新的 A 足迹供排行和回跳使用。 */
internal fun List<ActivityEntry>.lastConsecutiveVisit(next: ActivityEntry, zone: ZoneId): ActivityEntry? =
    firstOrNull()?.takeIf { it.canContinue(next, zone) }

/** 快速返回同一章沿用本日足迹，但不把实测时间写进旧版估算记录。 */
internal fun ActivityEntry.canContinue(next: ActivityEntry, zone: ZoneId): Boolean =
    durationMillis != null && bookId == next.bookId && chapterId == next.chapterId && sourceId == next.sourceId &&
        type == next.type && next.at - at in 0L until 30_000L && at.readingDay(zone) == next.at.readingDay(zone)

/**
 * 用单调时钟得到的增量计时，挂起和后台不补算。墙钟只用于跨日拆分，不能用它推算时长。
 * 只更新本次打开产生的记录，避免退出后的延迟写入命中新章节或复活已删除的记录。
 */
internal fun LibraryFile.withReadingTime(
    visitId: String, endAt: Long, elapsed: Long, zone: ZoneId = ZoneId.systemDefault(),
): LibraryFile {
    if (elapsed <= 0) return this
    val visit = activities.firstOrNull { it.id == visitId && it.durationMillis != null } ?: return this
    val day = visit.at.readingDay(zone)
    val entries = activities.toMutableList()
    var from = endAt - elapsed.coerceAtMost(60_000L)
    while (from < endAt) {
        val date = from.readingDay(zone)
        val until = minOf(endAt, date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        val index = if (date == day) entries.indexOfFirst { it.id == visit.id } else entries.indexOfFirst {
            it.continuedFrom == visit.id && it.bookId == visit.bookId && it.chapterId == visit.chapterId &&
                it.sourceId == visit.sourceId && it.type == visit.type && it.at.readingDay(zone) == date
        }
        val duration = until - from
        if (index < 0) {
            // 导入的 ID 可能已经达到长度上限，跨日记录使用全新 ID，不靠拼接推断关联。
            entries.add(0, visit.copy(id = java.util.UUID.randomUUID().toString(), at = from,
                continuedFrom = visit.id, durationMillis = duration))
        } else {
            val current = entries[index]
            val changed = current.durationMillis ?: return this
            entries[index] = current.copy(durationMillis = (changed + duration).coerceAtMost(MAX_READING_DAY_MS))
        }
        from = until
    }
    return copy(activities = entries.take(200))
}

/** 旧版单章换源后按整书来源记足迹。只有目录中唯一的同 ID 章节才能补齐实际来源。 */
internal fun LibraryFile.withLegacyActivitySources(): LibraryFile {
    if (activities.none { it.durationMillis == null }) return this
    val byId = books.associateBy { it.id }
    val chapters = mutableMapOf<String, Map<String, String?>>()
    return copy(activities = activities.map { entry ->
        val book = byId[entry.bookId]
        if (entry.durationMillis != null || book == null || entry.sourceId != book.sourceId) return@map entry
        val replacements = chapters.getOrPut(book.id) {
            val seen = hashSetOf<String>()
            buildMap {
                for (chapter in book.chapters) {
                    if (!seen.add(chapter.id)) remove(chapter.id)
                    else if (chapter.sourceId != null) put(chapter.id, chapter.sourceId)
                }
            }
        }
        replacements[entry.chapterId]?.let { entry.copy(sourceId = it) } ?: entry
    })
}

/** 重复恢复同一次阅读的多份快照时只取更完整的累计时间，不相加，也不串到碰巧同 ID 的其他记录。 */
internal fun mergeActivityTimes(local: List<ActivityEntry>, incoming: List<ActivityEntry>): List<ActivityEntry> {
    val merged = local.associateByTo(linkedMapOf()) { it.id }
    for (entry in incoming) {
        val old = merged[entry.id]
        if (old == null || (old.copy(durationMillis = entry.durationMillis) == entry &&
                (entry.durationMillis ?: -1L) > (old.durationMillis ?: -1L))) {
            merged[entry.id] = entry
        }
    }
    return merged.values.sortedByDescending { it.at }.take(200)
}
