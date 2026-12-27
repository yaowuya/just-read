package app.justread.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.justread.R
import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.ui.LibraryViewModel
import app.justread.ui.READING_HISTORY_LIMIT
import app.justread.ui.measuredReadingMillis
import app.justread.ui.recentReadingEntries
import app.justread.ui.theme.bodyGutter
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val historyTypes = mapOf("all" to "全部", "open" to "打开章节", "switch" to "切换章节", "finish" to "读完")
private val historyPeriods = mapOf("all" to "全部时间", "today" to "今日", "month" to "本月", "week" to "本周", "last" to "上周")
private val historyClock = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
private enum class HistoryView(val label: String) { Timeline("时间轴"), Chapters("章节汇总"), Books("书籍排行") }

/** A moved chapter is still identifiable. Never use a replacement chapter at its old index. */
internal fun Book.boundChapterIndex(savedSource: String?, chapterId: String): Int? {
    if (chapterId.isBlank() || metadataOnly) return null
    return chapters.indexOfFirst {
        it.id == chapterId && (savedSource == it.sourceOf(this) || savedSource == sourceId)
    }.takeIf { it >= 0 }
}

internal fun bookFilterOptions(ids: List<String>, books: Map<String, Book>): Map<String, String> {
    val choices = ids.distinct().mapNotNull { books[it] }
    val byTitle = choices.groupingBy { it.title }.eachCount()
    return mapOf("" to "全部书") + choices.associate { book ->
        book.id to if (byTitle[book.title] == 1) book.title else "${book.title} · ${book.author}"
    }
}

/** 时间轴和两种汇总共用筛选范围，单条删除仅在时间轴提供。 */
@Composable
internal fun HistoryPage(model: LibraryViewModel, onBack: () -> Unit, onOpen: (Book, Int, Int) -> Unit) {
    val snapshot by model.library.collectAsStateWithLifecycle()
    val file = snapshot.file
    var view by rememberSaveable { mutableStateOf(HistoryView.Timeline) }
    var period by rememberSaveable { mutableStateOf("all") }
    var type by rememberSaveable { mutableStateOf("all") }
    var bookFilter by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf(emptySet<String>()) }
    val booksById = remember(file.books) { file.books.associateBy { it.id } }
    val choices = remember(file.activities, booksById) {
        bookFilterOptions(recentReadingEntries(file.activities).map { it.bookId }, booksById)
    }
    val activeBook = bookFilter.takeIf { it in choices }.orEmpty()
    val now = historyDate()
    val selection = remember(file, period, type, activeBook, now) {
        historyFor(file, period, type, activeBook, now.toLocalDate(), now.zone)
    }
    val visible = selection.entries
    val filtered = selection.filtered

    TaskPage(
        title = "阅读记录",
        subtitle = "仅保留最近 $READING_HISTORY_LIMIT 条阅读足迹",
        onBack = onBack,
        actions = {
            TextButton(
                enabled = visible.isNotEmpty() && !model.busy,
                onClick = { deleting = visible.mapTo(mutableSetOf()) { it.id } },
            ) { Text(if (filtered) "清空筛选结果" else "清空") }
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = bodyGutter, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (model.busy) item { BusyBar(true) }
            item { ChipRow(HistoryView.entries, view, { it.label }, { view = it }) }
            item { ChipRow(historyPeriods.keys.toList(), period, { historyPeriods.getValue(it) }, { period = it }) }
            if (choices.size > 2 || activeBook.isNotEmpty()) {
                item { ChipRow(choices.keys.toList(), activeBook, { choices.getValue(it) }, { bookFilter = it }) }
            }
            item { ChipRow(historyTypes.keys.toList(), type, { historyTypes.getValue(it) }, { type = it }) }
            item { HistoryTotals(selection) }
            if (visible.isEmpty()) {
                item {
                    EmptyState(
                        icon = R.drawable.ic_design_clock,
                        title = if (filtered) "没有匹配的阅读足迹" else "还没有阅读足迹",
                        text = if (filtered) "试试其他时间、书籍或阅读事件。" else "打开或切换章节后，这里会留下记录。",
                    ) {
                        if (filtered) TextButton(onClick = {
                            period = "all"
                            type = "all"
                            bookFilter = ""
                        }) { Text("重置筛选") }
                    }
                }
            }
            historyRows(view, selection, now) { entry, detail, rank ->
                HistoryRow(
                    entry = entry,
                    book = booksById[entry.bookId],
                    title = choices[entry.bookId] ?: "已移除的书籍",
                    detail = detail,
                    rank = rank,
                    onOpen = { model.library.value.file.openHistoryEntry(entry, onOpen) },
                    busy = model.busy,
                    onDelete = if (view == HistoryView.Timeline) ({ deleting = setOf(entry.id) }) else null,
                )
            }
        }
    }
    if (deleting.isNotEmpty()) {
        ConfirmDialog(
            title = "删除 ${deleting.size} 条阅读足迹？",
            body = "同时删除这些足迹的阅读时长。书籍、阅读进度、笔记与书签都会保留。此操作无法撤销。",
            confirmLabel = "删除",
            danger = true,
            onConfirm = {
                model.deleteHistory(deleting)
                deleting = emptySet()
            },
            onDismiss = { deleting = emptySet() },
        )
    }
}

// 留在页面跨日或隔天从后台返回时，今日、本月与清空范围一起更新。
@Composable
private fun historyDate(): ZonedDateTime {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val date by produceState(ZonedDateTime.now(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val now = ZonedDateTime.now()
                value = now
                val tomorrow = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                delay(tomorrow.toInstant().toEpochMilli() - now.toInstant().toEpochMilli())
            }
        }
    }
    return date
}

@Composable
private fun HistoryTotals(selection: HistorySelection) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (selection.entries.isNotEmpty()) {
            Text(
                "${selection.entries.size} 条足迹 · ${selection.durationLabel}",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Text(
            "阅读 ${selection.readingDays} 天 · ${selection.bookCount} 本书 · ${selection.noteCount} 条笔记与书签",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun LazyListScope.historyRows(
    view: HistoryView,
    selection: HistorySelection,
    now: ZonedDateTime,
    row: @Composable (entry: ActivityEntry, detail: String, rank: Int?) -> Unit,
) {
    when (view) {
        HistoryView.Timeline -> selection.days.forEach { (date, visits) ->
            item(key = "day-$date") {
                val duration = historyDurationLabel(measuredReadingMillis(visits))
                SectionLabel(
                    "${dayLabel(date, now.toLocalDate())} · ${visits.size} 条 · $duration",
                    Modifier.semantics { heading() },
                )
            }
            items(visits, key = { "visit-${it.id}" }) { visit ->
                val clock = Instant.ofEpochMilli(visit.at).atZone(now.zone).format(historyClock)
                val event = historyTypes[visit.type] ?: "阅读"
                row(visit, "$clock · $event · ${historyDurationLabel(visit.durationMillis)}", null)
            }
        }
        HistoryView.Chapters -> items(selection.chapters, key = { "chapter-${it.latest.id}" }) { group ->
            val duration = historyDurationLabel(group.durationMillis)
            row(group.latest, "${group.count} 条足迹 · $duration · ${timeLabel(group.latest.at)}", null)
        }
        HistoryView.Books -> itemsIndexed(
            selection.bookRanking, key = { _, group -> "book-${group.latest.bookId}" },
        ) { index, group ->
            val duration = historyDurationLabel(group.durationMillis)
            row(group.latest, "${group.chapterCount} 章 · ${group.count} 条足迹 · $duration", index + 1)
        }
    }
}

private fun dayLabel(day: LocalDate, today: LocalDate): String = when {
    day == today -> "今天"
    day == today.minusDays(1) -> "昨天"
    day.year == today.year -> "${day.monthValue}月${day.dayOfMonth}日"
    else -> "${day.year}年${day.monthValue}月${day.dayOfMonth}日"
}

@Composable
private fun HistoryRow(
    entry: ActivityEntry,
    book: Book?,
    title: String,
    detail: String,
    rank: Int?,
    onOpen: () -> Unit,
    busy: Boolean,
    onDelete: (() -> Unit)?,
) {
    val chapter = remember(book, entry) {
        book?.historyChapterIndex(entry)?.let { book.chapters[it] }
    }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).clickable(
                enabled = chapter != null, role = Role.Button, onClickLabel = "回到这里", onClick = onOpen,
            ).padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                if (rank == null) title else "第 $rank 名 · $title",
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    chapter == null -> "书源或章节已变化，无法定位"
                    rank != null -> "最近阅读 · ${chapter.title}"
                    else -> chapter.title
                },
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, enabled = !busy) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除这条足迹，$title，$detail")
            }
        }
    }
    HorizontalDivider(color = colors.outlineVariant)
}
